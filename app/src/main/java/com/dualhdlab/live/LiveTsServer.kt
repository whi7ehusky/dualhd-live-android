package com.dualhdlab.live

import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.net.Uri
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

/**
 * Serves live 188-byte ATSC MPEG-TS packets at http://127.0.0.1:8080/live.ts
 * directly to VLC for Android, ExoPlayer, or any video/mp2t player.
 * No looping file needed.
 */
class LiveTsServer(val port: Int = 8080) {
    @Volatile private var running = false
    private var serverSocket: ServerSocket? = null

    val streamUrl: String get() = "http://127.0.0.1:$port/live.ts"

    fun start(
        tuner: DualHdTuner,
        tunerIndex: Int,
        epIn: UsbEndpoint,
        conn: UsbDeviceConnection,
        onStatus: (String) -> Unit
    ) {
        stop()
        running = true
        thread(name = "DualHdLiveHttp", isDaemon = true) {
            try {
                val ss = ServerSocket()
                ss.reuseAddress = true
                ss.bind(InetSocketAddress(InetAddress.getByName("127.0.0.1"), port))
                serverSocket = ss
                onStatus("Streaming ready at $streamUrl")

                while (running) {
                    val client = try { ss.accept() } catch (_: Exception) { break }
                    onStatus("Player connected — streaming live ATSC…")
                    // Flush stale bytes from EM28174 FIFO right before streaming
                    try {
                        tuner.setTsCapture(tunerIndex, false)
                        tuner.setTsCapture(tunerIndex, true)
                    } catch (_: Exception) {}

                    val buf = ByteArray(188 * 256)
                    try {
                        // Drain player HTTP request headers cleanly before streaming TS bytes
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

                        val out = client.getOutputStream()
                        out.write(
                            ("HTTP/1.1 200 OK\r\n" +
                                "Content-Type: video/mp2t\r\n" +
                                "Cache-Control: no-cache\r\n" +
                                "Connection: close\r\n\r\n").toByteArray()
                        )
                        out.flush()
                        while (running) {
                            val n = conn.bulkTransfer(epIn, buf, buf.size, 1000)
                            if (n > 0) out.write(buf, 0, n)
                        }
                    } catch (_: Exception) {
                        // Player disconnected or stopped
                    } finally {
                        try { tuner.setTsCapture(tunerIndex, false) } catch (_: Exception) {}
                        try { client.close() } catch (_: Exception) {}
                        if (running) onStatus("Waiting for player at $streamUrl")
                    }
                }
            } catch (e: Exception) {
                onStatus("HTTP error: ${e.message}")
            }
        }
    }

    fun stop() {
        running = false
        try { serverSocket?.close() } catch (_: Exception) {}
        serverSocket = null
    }

    fun openInVlc(context: Context) {
        val vlcIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.parse(streamUrl), "video/mp2t")
            setPackage("org.videolan.vlc")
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
