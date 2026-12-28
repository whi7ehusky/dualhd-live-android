package com.dualhdlab.live

import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbRequest
import android.net.Uri
import android.os.Process
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

data class LiveStats(
    val mbPerSec: Double,
    val syncLocked: Boolean,
    val resyncCount: Long,
    val droppedBytes: Long,
    val clientConnected: Boolean,
    val readerMode: String
)

/**
 * Streaming MPEG-TS 188-byte packet aligner.
 * Locks onto 5 consecutive 0x47 sync bytes spaced 188 bytes apart and only emits
 * complete aligned 188-byte packets so VLC gets clean video + AC-3 audio instantly.
 */
private class TsSyncAligner {
    private val pktSize = 188
    private val requiredSyncs = 5
    private val scratch = ByteArray(65536)
    private var len = 0
    @Volatile var locked = false
        private set
    var resyncCount = 0L
        private set

    fun push(data: ByteArray, count: Int, onAligned: (ByteArray, Int, Int) -> Unit) {
        var inOff = 0
        while (inOff < count) {
            val space = scratch.size - len
            val copy = minOf(space, count - inOff)
            System.arraycopy(data, inOff, scratch, len, copy)
            len += copy
            inOff += copy
            drain(onAligned)
        }
    }

    private fun drain(onAligned: (ByteArray, Int, Int) -> Unit) {
        var pos = 0
        while (true) {
            if (!locked) {
                val needed = pktSize * (requiredSyncs - 1) + 1
                if (len - pos < needed) break
                var found = -1
                val limit = len - needed
                var i = pos
                while (i <= limit) {
                    if ((scratch[i].toInt() and 0xFF) == 0x47 &&
                        (scratch[i + pktSize].toInt() and 0xFF) == 0x47 &&
                        (scratch[i + pktSize * 2].toInt() and 0xFF) == 0x47 &&
                        (scratch[i + pktSize * 3].toInt() and 0xFF) == 0x47 &&
                        (scratch[i + pktSize * 4].toInt() and 0xFF) == 0x47
                    ) {
                        found = i
                        break
                    }
                    i++
                }
                if (found < 0) {
                    // Keep trailing tail that could start a sync sequence next chunk
                    pos = maxOf(pos, len - (needed - 1))
                    break
                }
                pos = found
                locked = true
            }

            // Locked: emit the longest contiguous run of clean 0x47-aligned packets
            val runStart = pos
            while (len - pos >= pktSize && (scratch[pos].toInt() and 0xFF) == 0x47) {
                pos += pktSize
            }
            if (pos > runStart) {
                onAligned(scratch, runStart, pos - runStart)
            }
            if (len - pos >= pktSize && (scratch[pos].toInt() and 0xFF) != 0x47) {
                locked = false
                resyncCount++
                pos++
            } else {
                break
            }
        }

        if (pos > 0) {
            val rem = len - pos
            if (rem > 0) System.arraycopy(scratch, pos, scratch, 0, rem)
            len = rem
        }
    }
}

/**
 * High-throughput live MPEG-TS server (http://127.0.0.1:8080/live.ts):
 * - Optimized for arm64-v8a / Android 15 (Moto G Stylus 2025) & older Android 10 devices
 * - Dedicated urgent-priority USB reader thread using 16x pipelined 16 KB async UsbRequests (256 KB in flight)
 * - 16.5 MB (~6.8 s of 19.39 Mbps ATSC) packet-aligned ring buffer decoupling USB from VLC TCP writes
 * - PAT-aligned (PID 0x0000) start + selectable 5s / 3s / 1s read-ahead burst
 * - Continuous capture across VLC probe/reconnects so video starts immediately & stays smooth
 */
class LiveTsServer(val port: Int = 8080) {
    companion object {
        private const val USB_BUF_SIZE = 16384 // 32 * 512B; safe on all Android kernels, holds 64*188=12032B EM28174 burst
        private const val USB_QUEUE_DEPTH = 16 // 256 KB always in flight inside kernel USB host
        private const val RING_PACKETS = 88000 // 16.54 MB exact multiple of 188B (~6.8 seconds of live ATSC 1.0)
        private const val RING_SIZE = RING_PACKETS * 188
        private const val ATSC_BYTES_PER_SEC = 2_424_000L // 19.39 Mbps
        private const val PAT_SCAN_LIMIT = 188 * 2048 // scan up to ~384 KB to start right on a PAT packet
    }

    @Volatile var leadInSeconds: Int = 5

    val streamUrl: String get() = "http://127.0.0.1:$port/live.ts"

    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private var activeClient: Socket? = null
    private var usbThread: Thread? = null
    private var httpThread: Thread? = null
    private var statsThread: Thread? = null
    private var activeTuner: DualHdTuner? = null
    private var activeTunerIndex: Int = 0

    // Packet-aligned circular ring buffer (guarded by ringLock)
    private val ringLock = Object()
    private val ring = ByteArray(RING_SIZE)
    private var ringWritePos = 0L // monotonically increasing byte offset (always multiple of 188)
    private var ringDroppedBytes = 0L
    private var lastRawBytes = AtomicLong(0L)
    private val clientConnected = AtomicBoolean(false)
    private val clientGeneration = AtomicInteger(0)
    @Volatile private var readerMode = "UsbRequest x16"

    fun start(
        tuner: DualHdTuner,
        tunerIndex: Int,
        epIn: UsbEndpoint,
        conn: UsbDeviceConnection,
        onStatus: (String) -> Unit,
        onStats: ((LiveStats) -> Unit)? = null
    ) {
        stop()
        running.set(true)
        activeTuner = tuner
        activeTunerIndex = tunerIndex
        lastRawBytes.set(0L)
        synchronized(ringLock) {
            ringWritePos = 0L
            ringDroppedBytes = 0L
        }
        val aligner = TsSyncAligner()

        // Flush stale mid-packet bytes once right before starting continuous capture
        try {
            tuner.setTsCapture(tunerIndex, false)
            tuner.setTsCapture(tunerIndex, true)
        } catch (_: Exception) {}

        // 1. Dedicated urgent-priority USB producer thread
        usbThread = thread(name = "DualHdUsbReader", isDaemon = true) {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_DISPLAY)
            runUsbLoop(epIn, conn, aligner, onStatus)
        }

        // 2. HTTP server thread (handles VLC probes, HEAD, and instant reconnects)
        httpThread = thread(name = "DualHdLiveHttp", isDaemon = true) {
            try {
                val ss = ServerSocket()
                ss.reuseAddress = true
                ss.bind(InetSocketAddress(InetAddress.getByName("127.0.0.1"), port))
                serverSocket = ss
                onStatus("Ready — tap Open Live in VLC!")

                while (running.get()) {
                    val client = try { ss.accept() } catch (_: Exception) { break }
                    val gen = clientGeneration.incrementAndGet()
                    thread(name = "DualHdHttpClient-$gen", isDaemon = true) {
                        serveClient(client, gen, onStatus)
                    }
                }
            } catch (e: Exception) {
                if (running.get()) onStatus("HTTP error: ${e.message}")
            }
        }

        // 3. 1 Hz throughput & sync telemetry thread
        statsThread = thread(name = "DualHdStats", isDaemon = true) {
            var prevBytes = 0L
            var prevTime = System.nanoTime()
            while (running.get()) {
                try { Thread.sleep(1000) } catch (_: InterruptedException) { break }
                if (!running.get()) break
                val now = System.nanoTime()
                val cur = lastRawBytes.get()
                val dt = (now - prevTime) / 1e9
                val mbps = if (dt > 0.05) ((cur - prevBytes) / (1024.0 * 1024.0)) / dt else 0.0
                prevBytes = cur
                prevTime = now
                val dropped = synchronized(ringLock) { ringDroppedBytes }
                onStats?.invoke(
                    LiveStats(
                        mbPerSec = mbps,
                        syncLocked = aligner.locked,
                        resyncCount = aligner.resyncCount,
                        droppedBytes = dropped,
                        clientConnected = clientConnected.get(),
                        readerMode = readerMode
                    )
                )
            }
        }
    }

    private fun runUsbLoop(
        epIn: UsbEndpoint,
        conn: UsbDeviceConnection,
        aligner: TsSyncAligner,
        onStatus: (String) -> Unit
    ) {
        val requests = ArrayList<UsbRequest>(USB_QUEUE_DEPTH)
        val buffers = ArrayList<ByteBuffer>(USB_QUEUE_DEPTH)
        val copyBuf = ByteArray(USB_BUF_SIZE)
        var useAsync = true

        try {
            for (i in 0 until USB_QUEUE_DEPTH) {
                val req = UsbRequest()
                if (!req.initialize(conn, epIn)) {
                    useAsync = false
                    break
                }
                req.clientData = i
                val buf = ByteBuffer.allocateDirect(USB_BUF_SIZE)
                buf.clear()
                if (!req.queue(buf)) {
                    req.close()
                    useAsync = false
                    break
                }
                requests.add(req)
                buffers.add(buf)
            }

            if (useAsync && requests.isNotEmpty()) {
                readerMode = "UsbRequest x${requests.size}"
                while (running.get()) {
                    val completed = try {
                        conn.requestWait(300)
                    } catch (_: TimeoutException) {
                        continue
                    } catch (e: Exception) {
                        if (running.get()) onStatus("USB read error: ${e.message}")
                        break
                    } ?: continue

                    if (!running.get()) break
                    val idx = (completed.clientData as? Int) ?: continue
                    if (idx !in buffers.indices) continue
                    val buf = buffers[idx]
                    val readLen = buf.position()

                    if (readLen > 0) {
                        buf.flip()
                        buf.get(copyBuf, 0, readLen)
                    }

                    // Re-queue DMA buffer IMMEDIATELY before parsing so kernel stays 100% fed
                    buf.clear()
                    if (!completed.queue(buf)) {
                        if (running.get()) onStatus("USB re-queue failed — switching to fallback")
                        useAsync = false
                        break
                    }

                    if (readLen > 0) {
                        lastRawBytes.addAndGet(readLen.toLong())
                        aligner.push(copyBuf, readLen) { aligned, off, len ->
                            pushRing(aligned, off, len)
                        }
                    }
                }
            }

            // Cancel & close all async requests BEFORE falling back so nothing competes on EP IN
            for (req in requests) {
                try { req.cancel() } catch (_: Exception) {}
            }
            for (req in requests) {
                try { req.close() } catch (_: Exception) {}
            }
            requests.clear()

            // Fallback path if async UsbRequest isn't supported on this device kernel
            if (!useAsync && running.get()) {
                readerMode = "BulkSync 16KB"
                while (running.get()) {
                    val n = conn.bulkTransfer(epIn, copyBuf, copyBuf.size, 500)
                    if (n > 0) {
                        lastRawBytes.addAndGet(n.toLong())
                        aligner.push(copyBuf, n) { aligned, off, len ->
                            pushRing(aligned, off, len)
                        }
                    }
                }
            }
        } finally {
            for (req in requests) {
                try { req.cancel() } catch (_: Exception) {}
            }
            for (req in requests) {
                try { req.close() } catch (_: Exception) {}
            }
        }
    }

    private fun pushRing(data: ByteArray, off: Int, len: Int) {
        synchronized(ringLock) {
            var remaining = len
            var srcOff = off
            while (remaining > 0) {
                val ringIdx = (ringWritePos % RING_SIZE).toInt()
                val chunk = minOf(remaining, RING_SIZE - ringIdx)
                System.arraycopy(data, srcOff, ring, ringIdx, chunk)
                ringWritePos += chunk
                srcOff += chunk
                remaining -= chunk
            }
            if (clientConnected.get()) ringLock.notify()
        }
    }

    private fun serveClient(client: Socket, gen: Int, onStatus: (String) -> Unit) {
        var isRealStream = false
        try {
            client.tcpNoDelay = true
            client.sendBufferSize = 1024 * 1024
            client.soTimeout = 1500

            val input = client.getInputStream()
            val reqBuf = ByteArray(1024)
            var seen = ""
            while (!seen.contains("\r\n\r\n") && seen.length < 4096) {
                val r = try { input.read(reqBuf) } catch (_: Exception) { break }
                if (r <= 0) break
                seen += String(reqBuf, 0, r)
            }
            client.soTimeout = 0

            val firstLine = seen.substringBefore("\r\n").trim()
            val isHead = firstLine.startsWith("HEAD ")
            val isFavicon = firstLine.contains("favicon", ignoreCase = true)

            val out = client.getOutputStream()
            if (isFavicon) {
                out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                out.flush()
                return
            }

            out.write(
                ("HTTP/1.1 200 OK\r\n" +
                    "Content-Type: video/mp2t\r\n" +
                    "Accept-Ranges: none\r\n" +
                    "Cache-Control: no-cache, no-store\r\n" +
                    "Connection: close\r\n\r\n").toByteArray()
            )
            out.flush()
            if (isHead) return

            // Only replace previous client once a real GET /live.ts stream request arrives
            isRealStream = true
            synchronized(ringLock) {
                try { activeClient?.close() } catch (_: Exception) {}
                activeClient = client
            }
            clientConnected.set(true)
            onStatus("VLC connected — live ATSC (${leadInSeconds}s read-ahead)!")

            // Start up to leadInSeconds behind the live edge (without blocking if less is buffered),
            // snapped to the first PAT packet (PID 0x0000) so VLC locks video + AC-3 instantly.
            val leadInBytes = ((leadInSeconds.coerceIn(1, 5) * ATSC_BYTES_PER_SEC) / 188L) * 188L
            var readPos: Long
            synchronized(ringLock) {
                val startRaw = maxOf(0L, ringWritePos - leadInBytes)
                var candidate = (startRaw / 188L) * 188L
                val scanEnd = minOf(ringWritePos, candidate + PAT_SCAN_LIMIT)
                while (candidate + 188L <= scanEnd) {
                    val idx = (candidate % RING_SIZE).toInt()
                    val b0 = ring[idx].toInt() and 0xFF
                    val b1 = ring[(idx + 1) % RING_SIZE].toInt() and 0xFF
                    val b2 = ring[(idx + 2) % RING_SIZE].toInt() and 0xFF
                    val pid = ((b1 and 0x1F) shl 8) or b2
                    if (b0 == 0x47 && pid == 0x0000) break
                    candidate += 188L
                }
                readPos = if (candidate + 188L <= ringWritePos) candidate else (startRaw / 188L) * 188L
            }

            val sendBuf = ByteArray(188 * 512) // ~96 KB TCP bursts (fewer syscalls on arm64)
            while (running.get() && clientGeneration.get() == gen) {
                var toSend = 0
                synchronized(ringLock) {
                    while (running.get() && clientGeneration.get() == gen && readPos >= ringWritePos) {
                        try { ringLock.wait(250) } catch (_: InterruptedException) { break }
                    }
                    if (!running.get() || clientGeneration.get() != gen) return@synchronized

                    // Detect ring overrun and jump forward by exact 188-byte packets
                    val maxLag = (RING_SIZE - (188 * 2048)).toLong()
                    if (ringWritePos - readPos > maxLag) {
                        val jumpBytes = minOf(leadInBytes, maxLag / 2L)
                        val nextRaw = ringWritePos - jumpBytes
                        val nextAligned = (nextRaw / 188L) * 188L
                        ringDroppedBytes += maxOf(0L, nextAligned - readPos)
                        readPos = nextAligned
                    }

                    val avail = (ringWritePos - readPos).toInt()
                    val alignedAvail = (avail / 188) * 188
                    toSend = minOf(sendBuf.size, alignedAvail)
                    if (toSend > 0) {
                        var dstOff = 0
                        var left = toSend
                        while (left > 0) {
                            val idx = (readPos % RING_SIZE).toInt()
                            val chunk = minOf(left, RING_SIZE - idx)
                            System.arraycopy(ring, idx, sendBuf, dstOff, chunk)
                            readPos += chunk
                            dstOff += chunk
                            left -= chunk
                        }
                    }
                }
                if (toSend > 0) {
                    out.write(sendBuf, 0, toSend)
                }
            }
        } catch (_: Exception) {
            // Player closed, paused, or switched channel
        } finally {
            if (isRealStream && clientGeneration.get() == gen) {
                clientConnected.set(false)
                if (running.get()) {
                    onStatus("Streaming idle — tap Open Live in VLC")
                }
            }
            try { client.close() } catch (_: Exception) {}
        }
    }

    fun stop() {
        running.set(false)
        clientConnected.set(false)
        clientGeneration.incrementAndGet()
        synchronized(ringLock) { ringLock.notifyAll() }
        try { activeClient?.close() } catch (_: Exception) {}
        activeClient = null
        try { serverSocket?.close() } catch (_: Exception) {}
        serverSocket = null

        usbThread?.let {
            try { it.join(1200) } catch (_: InterruptedException) {}
        }
        usbThread = null
        httpThread?.let {
            try { it.join(400) } catch (_: InterruptedException) {}
        }
        httpThread = null
        statsThread?.interrupt()
        statsThread = null

        try {
            activeTuner?.setTsCapture(activeTunerIndex, false)
        } catch (_: Exception) {}
        activeTuner = null
    }

    fun openInVlc(context: Context, stationTitle: String = "DualHD Live ATSC") {
        val vlcIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.parse(streamUrl), "video/mp2t")
            setPackage("org.videolan.vlc")
            putExtra("title", stationTitle)
            putExtra("from_start", false)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(vlcIntent)
        } catch (_: Exception) {
            val generic = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(Uri.parse(streamUrl), "video/mp2t")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(Intent.createChooser(generic, "Open live ATSC stream"))
        }
    }
}
