package com.dualhdlab.live

import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbRequest
import android.net.Uri
import android.os.Process
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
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

data class SubchannelInfo(
    val programNumber: Int,
    val major: Int,
    val minor: Int,
    val shortName: String,
    val pmtPid: Int,
    val pcrPid: Int,
    val elementaryPids: Set<Int>,
    val videoCodec: String,
    val audioCodec: String
) {
    val displayTitle: String
        get() = if (major > 0) "$major.$minor ${shortName.ifBlank { "Prog $programNumber" }}" else "Prog $programNumber"

    val codecSummary: String
        get() = listOf(videoCodec, audioCodec).filter { it.isNotEmpty() }.joinToString(" · ")
}

data class EasAlert(
    val eventId: Int,
    val originator: String,
    val eventCode: String,
    val text: String,
    val timestampMs: Long,
    val isRealAlert: Boolean = true,
    val dedupeKey: String = "",
    val source: String = "SCTE-18",
    val status: String = "",
    val messageType: String = "",
    val category: String = "",
    val responseType: String = "",
    val severity: String = "",
    val urgency: String = "",
    val certainty: String = "",
    val area: String = "",
    val polygon: String = "",
    val circle: String = "",
    val geocode: String = "",
    val sentTime: String = "",
    val effectiveTime: String = "",
    val onsetTime: String = "",
    val expiresTime: String = "",
    val durationLabel: String = "",
    val instruction: String = "",
    val urls: List<String> = emptyList(),
    val allFields: Map<String, String> = emptyMap(),
    val rawXml: String = "",
    val lat: Double? = null,
    val lon: Double? = null
)

private object MpegCrc32 {
    private val table = IntArray(256) { i ->
        var c = i shl 24
        repeat(8) {
            c = if ((c and Int.MIN_VALUE) != 0) (c shl 1) xor 0x04C11DB7 else (c shl 1)
        }
        c
    }

    fun compute(data: ByteArray, offset: Int, length: Int): Int {
        var crc = -1
        val end = offset + length
        var i = offset
        while (i < end) {
            val idx = ((crc ushr 24) xor (data[i].toInt() and 0xFF)) and 0xFF
            crc = (crc shl 8) xor table[idx]
            i++
        }
        return crc
    }

    fun verify(sec: ByteArray, len: Int): Boolean {
        if (len < 7) return false
        val secLen = ((sec[1].toInt() and 0x0F) shl 8) or (sec[2].toInt() and 0xFF)
        val total = 3 + secLen
        if (total < 7 || total > len) return false
        return compute(sec, 0, total) == 0
    }
}

private class PsiSectionAssembler {
    private val buf = ByteArray(4096)
    private var len = 0
    private var lastCc = -1
    private var active = false

    fun reset() {
        len = 0
        lastCc = -1
        active = false
    }

    fun pushPacket(pkt: ByteArray, off: Int, onSection: (ByteArray, Int) -> Unit) {
        val pusi = (pkt[off + 1].toInt() and 0x40) != 0
        val afc = (pkt[off + 3].toInt() ushr 4) and 0x03
        val cc = pkt[off + 3].toInt() and 0x0F
        if (afc != 1 && afc != 3) return
        if (lastCc >= 0 && ((lastCc + 1) and 0x0F) != cc) {
            active = false
            len = 0
        }
        lastCc = cc

        var p = off + 4
        val end = off + 188
        if (afc == 3) {
            if (p >= end) return
            p += 1 + (pkt[p].toInt() and 0xFF)
        }
        if (p >= end) return

        if (pusi) {
            val ptr = pkt[p].toInt() and 0xFF
            p += 1
            if (p + ptr > end) {
                active = false
                len = 0
                return
            }
            if (active && ptr > 0) {
                appendAndEmit(pkt, p, ptr, onSection)
            }
            p += ptr
            len = 0
            active = true
        }
        if (active && p < end) {
            appendAndEmit(pkt, p, end - p, onSection)
        }
    }

    private fun appendAndEmit(src: ByteArray, srcOff: Int, count: Int, onSection: (ByteArray, Int) -> Unit) {
        var idx = srcOff
        val limit = srcOff + count
        while (idx < limit) {
            if (len == 0 && (src[idx].toInt() and 0xFF) == 0xFF) {
                active = false
                return
            }
            val room = buf.size - len
            if (room <= 0) {
                len = 0
                active = false
                return
            }
            val copy = minOf(room, limit - idx)
            System.arraycopy(src, idx, buf, len, copy)
            len += copy
            idx += copy

            while (len >= 3) {
                if ((buf[0].toInt() and 0xFF) == 0xFF) {
                    len = 0
                    active = false
                    return
                }
                val secLen = ((buf[1].toInt() and 0x0F) shl 8) or (buf[2].toInt() and 0xFF)
                val total = 3 + secLen
                if (total > buf.size) {
                    len = 0
                    active = false
                    return
                }
                if (len < total) return
                onSection(buf, total)
                val rem = len - total
                if (rem > 0) System.arraycopy(buf, total, buf, 0, rem)
                len = rem
            }
        }
    }
}

data class WarnStatus(
    val pid0911Packets: Long,
    val pid038fPackets: Long,
    val heartbeatCount: Long,
    val lastHeartbeatMs: Long,
    val cmacCount: Long,
    val lastSeenMs: Long,
    val recordedBytes: Int,
    val recording: Boolean,
    val recentText: String
)

private object AtscMssDecoder {
    /** Decodes uncompressed ATSC A/65 Multiple String Structure (mode 0x00 Latin-1/UTF-8 & 0x3F UTF-16BE) */
    fun decode(data: ByteArray, start: Int, maxLen: Int): String {
        val end = minOf(data.size, start + maxLen)
        if (start >= end) return ""
        var idx = start
        val numStrings = data[idx].toInt() and 0xFF
        idx++
        val best = StringBuilder()
        for (i in 0 until numStrings) {
            if (idx + 4 > end) break
            val lang0 = (data[idx].toInt() and 0xFF).toChar()
            val lang1 = (data[idx + 1].toInt() and 0xFF).toChar()
            val lang2 = (data[idx + 2].toInt() and 0xFF).toChar()
            val lang = "$lang0$lang1$lang2"
            idx += 3
            val numSegs = data[idx].toInt() and 0xFF
            idx++
            val sb = StringBuilder()
            for (j in 0 until numSegs) {
                if (idx + 3 > end) break
                val comp = data[idx].toInt() and 0xFF
                val mode = data[idx + 1].toInt() and 0xFF
                val nBytes = data[idx + 2].toInt() and 0xFF
                idx += 3
                if (idx + nBytes > end) break
                if (comp == 0x00) {
                    if (mode == 0x3F) {
                        var k = idx
                        while (k + 1 < idx + nBytes) {
                            val ch = ((data[k].toInt() and 0xFF) shl 8) or (data[k + 1].toInt() and 0xFF)
                            if (ch in 0x20..0x7E || ch in 0xA0..0xFF) sb.append(ch.toChar())
                            k += 2
                        }
                    } else {
                        for (k in idx until idx + nBytes) {
                            val b = data[k].toInt() and 0xFF
                            if (b in 0x20..0x7E || b in 0xA0..0xFF) sb.append(b.toChar())
                        }
                    }
                }
                idx += nBytes
            }
            val candidate = sb.toString().trim()
            if (candidate.isNotEmpty()) {
                if (lang.equals("eng", ignoreCase = true)) return candidate
                if (best.isEmpty()) best.append(candidate)
            }
        }
        return best.toString().trim()
    }
}

/**
 * Low-overhead passive PSI/PSIP + PBS WARN monitor running alongside the live ring buffer:
 * - Discovers PAT + PMT + TVCT subchannels for in-app selection & /playlist.m3u
 * - Discovers MGT -> EIT-0..3 / ETT-0..3 for offline next-3 EPG schedule caching
 * - Monitors digital SCTE-18 EAS tables (PID 0x1FFB, table_id 0xD8) with CRC-32 check
 * - Monitors PBS WARN on BOTH PID 0x0911 (D2D manual hex 911) and 0x038F (dec 911) + raw .bin recorder
 */
class TsPsiMonitor(
    private val onSubchannels: (List<SubchannelInfo>) -> Unit,
    private val onEasAlert: (EasAlert) -> Unit,
    private val onEpgBatch: (List<EpgEvent>) -> Unit,
    private val onWarnUpdate: (WarnStatus) -> Unit
) {
    private val patAsm = PsiSectionAssembler()
    private val psipAsm = PsiSectionAssembler()
    private val pmtAsms = HashMap<Int, PsiSectionAssembler>()
    private val eitAsms = HashMap<Int, PsiSectionAssembler>()
    private val ettAsms = HashMap<Int, PsiSectionAssembler>()

    private var tsid = 0
    private val progToPmt = LinkedHashMap<Int, Int>()
    private val pmtToProg = HashMap<Int, Int>()
    private val pmtDetails = HashMap<Int, SubchannelInfo>()
    private val tvctNames = HashMap<Int, Triple<Int, Int, String>>()
    private val progToSourceId = HashMap<Int, Int>()
    private val sourceIdToLabel = HashMap<Int, String>()
    private val eitPids = HashSet<Int>()
    private val ettPids = HashSet<Int>()
    private val epgEvents = HashMap<Long, EpgEvent>()
    private val epgDescByKey = HashMap<Long, String>()
    private var lastEpgFlushMs = 0L
    private var epgDirty = false
    private val seenEasIds = HashSet<Int>()

    // PBS WARN monitor (watches both 0x0911 D2D WARN and 0x038F decimal 911)
    @Volatile var recordWarnEnabled: Boolean = false
    private val warnLock = Any()
    private val warnRecBuf = ByteArray(188 * 2560) // ~481 KB raw TS packet cap
    private var warnRecLen = 0
    private var warn0911Count = 0L
    private var warn038fCount = 0L
    private var warnHeartbeatCount = 0L
    private var warnLastHeartbeatMs = 0L
    private var warnCmacCount = 0L
    private var warnLastSeenMs = 0L
    private val warnSnippets = ArrayDeque<String>()
    private var warnStreamBuf = StringBuilder()
    private var lastWarnNotifyMs = 0L
    private val seenWarnAlerts = HashSet<String>()
    private val seenCmacMsgIds = HashSet<String>()

    @Volatile var currentTsid: Int = 0
        private set
    @Volatile var subchannelSnapshot: List<SubchannelInfo> = emptyList()
        private set
    @Volatile var programByNumber: Map<Int, SubchannelInfo> = emptyMap()
        private set

    private var lastPublishedKey = ""

    fun clearWarnRecording() = synchronized(warnLock) {
        warnRecLen = 0
    }

    fun getWarnRecordingBytes(): ByteArray = synchronized(warnLock) {
        warnRecBuf.copyOfRange(0, warnRecLen)
    }

    fun getWarnStatusSnapshot(): WarnStatus = synchronized(warnLock) {
        WarnStatus(
            pid0911Packets = warn0911Count,
            pid038fPackets = warn038fCount,
            heartbeatCount = warnHeartbeatCount,
            lastHeartbeatMs = warnLastHeartbeatMs,
            cmacCount = warnCmacCount,
            lastSeenMs = warnLastSeenMs,
            recordedBytes = warnRecLen,
            recording = recordWarnEnabled,
            recentText = warnSnippets.joinToString("\n")
        )
    }

    fun reset() {
        patAsm.reset()
        psipAsm.reset()
        pmtAsms.clear()
        eitAsms.clear()
        ettAsms.clear()
        tsid = 0
        currentTsid = 0
        progToPmt.clear()
        pmtToProg.clear()
        pmtDetails.clear()
        tvctNames.clear()
        progToSourceId.clear()
        sourceIdToLabel.clear()
        eitPids.clear()
        ettPids.clear()
        epgEvents.clear()
        epgDescByKey.clear()
        epgDirty = false
        lastEpgFlushMs = 0L
        seenEasIds.clear()
        subchannelSnapshot = emptyList()
        programByNumber = emptyMap()
        lastPublishedKey = ""
    }

    fun inspectAligned(data: ByteArray, off: Int, len: Int) {
        var p = off
        val end = off + len
        while (p + 188 <= end) {
            if ((data[p].toInt() and 0xFF) == 0x47) {
                val pid = ((data[p + 1].toInt() and 0x1F) shl 8) or (data[p + 2].toInt() and 0xFF)
                when {
                    pid == 0x0000 -> patAsm.pushPacket(data, p) { sec, slen -> parsePat(sec, slen) }
                    pid == 0x1FFB -> psipAsm.pushPacket(data, p) { sec, slen -> parsePsip(sec, slen) }
                    pid == 0x0911 || pid == 0x038F -> inspectWarnPacket(data, p, pid)
                    pmtToProg.containsKey(pid) -> {
                        val asm = pmtAsms.getOrPut(pid) { PsiSectionAssembler() }
                        asm.pushPacket(data, p) { sec, slen -> parsePmt(sec, slen, pid) }
                    }
                    eitPids.contains(pid) -> {
                        val asm = eitAsms.getOrPut(pid) { PsiSectionAssembler() }
                        asm.pushPacket(data, p) { sec, slen -> parseEit(sec, slen) }
                    }
                    ettPids.contains(pid) -> {
                        val asm = ettAsms.getOrPut(pid) { PsiSectionAssembler() }
                        asm.pushPacket(data, p) { sec, slen -> parseEtt(sec, slen) }
                    }
                }
            }
            p += 188
        }

        val nowMs = System.currentTimeMillis()
        if (epgDirty && nowMs - lastEpgFlushMs >= 3000L && sourceIdToLabel.isNotEmpty()) {
            lastEpgFlushMs = nowMs
            epgDirty = false
            val batch = epgEvents.values.mapNotNull { ev ->
                val lbl = sourceIdToLabel[ev.sourceId] ?: return@mapNotNull null
                val desc = epgDescByKey[epgKey(ev.sourceId, ev.eventId)] ?: ev.description
                ev.copy(channelLabel = lbl, description = desc)
            }
            if (batch.isNotEmpty()) onEpgBatch(batch)
        }
    }

    private fun inspectWarnPacket(data: ByteArray, off: Int, pid: Int) {
        val nowMs = System.currentTimeMillis()
        var shouldNotify = false
        val pendingAlerts = ArrayList<EasAlert>()
        synchronized(warnLock) {
            if (pid == 0x0911) warn0911Count++ else warn038fCount++
            warnLastSeenMs = nowMs

            if (recordWarnEnabled && warnRecLen + 188 <= warnRecBuf.size) {
                System.arraycopy(data, off, warnRecBuf, warnRecLen, 188)
                warnRecLen += 188
            }

            // Strip TS header, adaptation field, pointer_field, and 0xFF stuffing
            // so CMAC 2.0 XML frames spanning multiple 0x0911 packets stay unbroken!
            val pusi = (data[off + 1].toInt() and 0x40) != 0
            val afc = (data[off + 3].toInt() ushr 4) and 0x03
            if (afc == 1 || afc == 3) {
                var p = off + 4
                val end = off + 188
                if (afc == 3 && p < end) p += 1 + (data[p].toInt() and 0xFF)
                // PBS WARN (D2D PID 0x0911) wraps 176-byte XML chunks behind an 8-byte
                // framing header (e.g. 4-byte epoch timestamp 'k4xx' + 4 padding bytes).
                // Detect and skip it cleanly so 'k4'/control bytes never leak into XML/URLs.
                if (p + 8 <= end) {
                    var nonPrint = 0
                    for (h in 0 until 8) {
                        val hb = data[p + h].toInt() and 0xFF
                        if (hb != 0xFF && hb !in 0x20..0x7E && hb != 0x0A && hb != 0x0D && hb != 0x09) nonPrint++
                    }
                    if (nonPrint >= 3) {
                        p += 8
                    } else if (pusi) {
                        p += 1 // standard MPEG-TS section pointer_field
                    }
                } else if (pusi && p < end) {
                    p += 1
                }
                while (p < end) {
                    val b = data[p].toInt() and 0xFF
                    if (b == 0xFF) {
                        p++
                        continue
                    }
                    if (b in 0x20..0x7E || b == 0x0A || b == 0x0D || b == 0x09) {
                        if (warnStreamBuf.length < 24576) warnStreamBuf.append(b.toChar())
                    }
                    p++
                }

                // 1. Detect PBS WARN "Heartbeat Message"
                var bufStr = warnStreamBuf.toString()
                val hbIdx = bufStr.indexOf("Heartbeat Message")
                if (hbIdx >= 0) {
                    warnHeartbeatCount++
                    warnLastHeartbeatMs = nowMs
                    addWarnSnippet("[0x${pid.toString(16).uppercase()}] ♥ Heartbeat Message")
                    warnStreamBuf.delete(0, hbIdx + "Heartbeat Message".length)
                    bufStr = warnStreamBuf.toString()
                    shouldNotify = true
                }

                // 2. Parse FEMA IPAWS CMAC 2.0 XML (<CMAC_Alert_Attributes>...</CMAC_Alert_Attributes>)
                while (true) {
                    val closeIdx = bufStr.indexOf("</CMAC_Alert_Attributes>")
                    if (closeIdx < 0) break
                    val openIdx = bufStr.lastIndexOf("<CMAC_Alert_Attributes", closeIdx)
                    if (openIdx >= 0) {
                        val frame = bufStr.substring(openIdx, closeIdx + "</CMAC_Alert_Attributes>".length)
                        val allFields = extractAllXmlFields(frame)
                        fun field(vararg names: String): String {
                            for (n in names) {
                                val v = allFields[n] ?: extractXmlTag(frame, n)
                                if (v.isNotBlank()) return v.trim()
                            }
                            return ""
                        }
                        val msgNum = field("CMAC_message_number", "CMAC_identifier")
                        val status = field("CMAC_status").ifEmpty { "Unknown" }
                        val msgType = field("CMAC_message_type").ifEmpty { "Alert" }
                        val category = field("CMAC_category")
                        val responseType = field("CMAC_response_type")
                        val sent = field("CMAC_sent_date_time")
                        val effective = field("CMAC_effective_date_time", "CMAC_effective")
                        val onset = field("CMAC_onset_date_time", "CMAC_onset")
                        val expires = field("CMAC_expires_date_time", "CMAC_expires")
                        val area = field("CMAC_area_description", "CMAC_text_area", "areaDesc")
                        val polygon = field("CMAC_polygon", "polygon")
                        val circle = field("CMAC_circle", "circle")
                        val geocode = field("CMAC_geocode", "CMAC_fips", "CMAC_cmas_geocode", "value")
                        val severity = field("CMAC_severity")
                        val urgency = field("CMAC_urgency")
                        val certainty = field("CMAC_certainty")
                        val eventCode = field("CMAC_event_code", "eventCode").ifEmpty { msgType }
                        val text = field("CMAC_text", "CMAC_text_short", "CMAC_long_text", "CMAC_message_text")
                        val instruction = field("CMAC_instruction", "CMAC_action")
                        val duration = computeDurationLabel(
                            effective.ifEmpty { onset.ifEmpty { sent } },
                            expires
                        )
                        val urls = extractUrls(frame)

                        val dedupeKey = msgNum.ifEmpty { "$status|$msgType|$sent|$area|$text" }
                        val isReal = !status.equals("System", ignoreCase = true) &&
                            !msgType.equals("Link Test", ignoreCase = true)

                        val summary = buildString {
                            append(if (isReal) "🚨 " else "ℹ ")
                            append("CMAC ").append(status).append(" / ").append(msgType)
                            if (msgNum.isNotEmpty()) append(" #").append(msgNum)
                            if (sent.isNotEmpty()) append(" · ").append(sent)
                            if (severity.isNotEmpty()) append(" (").append(severity).append(")")
                            if (duration.isNotEmpty()) append(" [").append(duration).append("]")
                            if (area.isNotEmpty()) append(" — ").append(area)
                            if (text.isNotEmpty()) append(": ").append(text)
                        }
                        addWarnSnippet(summary.take(180))

                        if (seenCmacMsgIds.add(dedupeKey)) {
                            warnCmacCount++
                            val detail = buildString {
                                append(status).append(" · ").append(msgType)
                                if (msgNum.isNotEmpty()) append(" [#").append(msgNum).append("]")
                                if (duration.isNotEmpty()) append(" · ").append(duration)
                                if (area.isNotEmpty()) append(" · ").append(area)
                                if (text.isNotEmpty()) append(" — ").append(text)
                            }
                            val baseAlert = EasAlert(
                                eventId = dedupeKey.hashCode() and 0xFFFF,
                                originator = "IPAWS",
                                eventCode = eventCode.take(24),
                                text = (if (text.isNotEmpty()) text else detail).take(600),
                                timestampMs = nowMs,
                                isRealAlert = isReal,
                                dedupeKey = dedupeKey,
                                source = "CMAC 2.0",
                                status = status,
                                messageType = msgType,
                                category = category,
                                responseType = responseType,
                                severity = severity,
                                urgency = urgency,
                                certainty = certainty,
                                area = area,
                                polygon = polygon,
                                circle = circle,
                                geocode = geocode,
                                sentTime = sent,
                                effectiveTime = effective,
                                onsetTime = onset,
                                expiresTime = expires,
                                durationLabel = duration,
                                instruction = instruction,
                                urls = urls,
                                allFields = allFields,
                                rawXml = frame.take(16384)
                            )
                            val pt = UsGeoLookup.resolve(baseAlert)
                            pendingAlerts.add(
                                if (pt != null) baseAlert.copy(lat = pt.first, lon = pt.second) else baseAlert
                            )
                            shouldNotify = true
                        }
                    }
                    warnStreamBuf.delete(0, closeIdx + "</CMAC_Alert_Attributes>".length)
                    bufStr = warnStreamBuf.toString()
                }

                // 3. Fallback CAP <alert>...</alert> extraction
                while (true) {
                    val capClose = bufStr.indexOf("</alert>")
                    if (capClose < 0) break
                    val capOpen = bufStr.lastIndexOf("<alert", capClose)
                    if (capOpen >= 0) {
                        val frame = bufStr.substring(capOpen, capClose + 8)
                        val allFields = extractAllXmlFields(frame)
                        val identifier = allFields["identifier"] ?: extractXmlTag(frame, "identifier")
                        val hl = allFields["headline"] ?: extractXmlTag(frame, "headline")
                        val ev = (allFields["event"] ?: extractXmlTag(frame, "event")).ifEmpty { "WARN" }
                        val desc = (allFields["description"] ?: extractXmlTag(frame, "description")).ifEmpty { hl }
                        val status = allFields["status"] ?: extractXmlTag(frame, "status")
                        val msgType = allFields["msgType"] ?: extractXmlTag(frame, "msgType")
                        val category = allFields["category"] ?: extractXmlTag(frame, "category")
                        val responseType = allFields["responseType"] ?: extractXmlTag(frame, "responseType")
                        val severity = allFields["severity"] ?: extractXmlTag(frame, "severity")
                        val urgency = allFields["urgency"] ?: extractXmlTag(frame, "urgency")
                        val certainty = allFields["certainty"] ?: extractXmlTag(frame, "certainty")
                        val area = allFields["areaDesc"] ?: extractXmlTag(frame, "areaDesc")
                        val polygon = allFields["polygon"] ?: extractXmlTag(frame, "polygon")
                        val circle = allFields["circle"] ?: extractXmlTag(frame, "circle")
                        val geocode = allFields["geocode"] ?: extractXmlTag(frame, "geocode")
                        val sent = allFields["sent"] ?: extractXmlTag(frame, "sent")
                        val effective = allFields["effective"] ?: extractXmlTag(frame, "effective")
                        val onset = allFields["onset"] ?: extractXmlTag(frame, "onset")
                        val expires = allFields["expires"] ?: extractXmlTag(frame, "expires")
                        val instruction = allFields["instruction"] ?: extractXmlTag(frame, "instruction")
                        val duration = computeDurationLabel(
                            effective.ifEmpty { onset.ifEmpty { sent } },
                            expires
                        )
                        val urls = extractUrls(frame)
                        val sig = identifier.ifEmpty { "$ev|$hl|$area|$sent" }
                        val isReal = !status.equals("System", ignoreCase = true) &&
                            !status.equals("Test", ignoreCase = true)
                        if ((hl.isNotEmpty() || desc.isNotEmpty()) && seenWarnAlerts.add(sig)) {
                            val baseAlert = EasAlert(
                                eventId = sig.hashCode() and 0xFFFF,
                                originator = "CAP",
                                eventCode = ev.take(24),
                                text = desc.take(600),
                                timestampMs = nowMs,
                                isRealAlert = isReal,
                                dedupeKey = sig,
                                source = "CAP XML",
                                status = status,
                                messageType = msgType.ifEmpty { ev },
                                category = category,
                                responseType = responseType,
                                severity = severity,
                                urgency = urgency,
                                certainty = certainty,
                                area = area,
                                polygon = polygon,
                                circle = circle,
                                geocode = geocode,
                                sentTime = sent,
                                effectiveTime = effective,
                                onsetTime = onset,
                                expiresTime = expires,
                                durationLabel = duration,
                                instruction = instruction,
                                urls = urls,
                                allFields = allFields,
                                rawXml = frame.take(16384)
                            )
                            val pt = UsGeoLookup.resolve(baseAlert)
                            pendingAlerts.add(
                                if (pt != null) baseAlert.copy(lat = pt.first, lon = pt.second) else baseAlert
                            )
                            addWarnSnippet("CAP $ev: ${desc.take(120)}")
                            shouldNotify = true
                        }
                    }
                    warnStreamBuf.delete(0, capClose + 8)
                    bufStr = warnStreamBuf.toString()
                }

                if (warnStreamBuf.length > 16000) {
                    warnStreamBuf.delete(0, 8000)
                }
            }

            if (nowMs - lastWarnNotifyMs >= 1000L) {
                lastWarnNotifyMs = nowMs
                shouldNotify = true
            }
        }
        pendingAlerts.forEach { onEasAlert(it) }
        if (shouldNotify) onWarnUpdate(getWarnStatusSnapshot())
    }

    private fun addWarnSnippet(line: String) {
        if (warnSnippets.isEmpty() || warnSnippets.first() != line) {
            warnSnippets.addFirst(line)
            while (warnSnippets.size > 10) warnSnippets.removeLast()
        }
    }

    private fun extractXmlTag(xml: String, tag: String): String {
        val regex = Regex("<(?:[A-Za-z0-9_-]+:)?${Regex.escape(tag)}(?:\\s[^>]*)?>([\\s\\S]*?)</(?:[A-Za-z0-9_-]+:)?${Regex.escape(tag)}>")
        val m = regex.find(xml) ?: return ""
        return m.groupValues[1].trim()
    }

    private fun extractAllXmlFields(xml: String): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        val regex = Regex("<([A-Za-z0-9_:-]+)(?:\\s[^>]*)?>([^<]+)</\\1>")
        for (m in regex.findAll(xml)) {
            val rawTag = m.groupValues[1]
            val cleanTag = if (rawTag.contains(':')) rawTag.substringAfter(':') else rawTag
            val v = m.groupValues[2].trim().replace(Regex("\\s+"), " ")
            if (v.isNotEmpty() && !map.containsKey(cleanTag)) {
                map[cleanTag] = v
            }
        }
        return map
    }

    private fun extractUrls(raw: String): List<String> {
        val set = LinkedHashSet<String>()
        val regex = Regex("""https?://[^\s<>'")]+""")
        for (m in regex.findAll(raw)) {
            val cleaned = m.value.trimEnd('.', ',', ';', ':')
            if (cleaned.length > 10) set.add(cleaned)
        }
        return set.toList()
    }

    private fun parseIsoMs(raw: String): Long? {
        if (raw.isBlank()) return null
        val s = raw.trim()
        val formats = listOf(
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd'T'HH:mm:ss.SSSXXX"
        )
        for (f in formats) {
            try {
                val sdf = SimpleDateFormat(f, Locale.US)
                sdf.timeZone = TimeZone.getTimeZone("UTC")
                val d = sdf.parse(s)
                if (d != null) return d.time
            } catch (_: Exception) {}
        }
        return null
    }

    private fun computeDurationLabel(startIso: String, endIso: String): String {
        val a = parseIsoMs(startIso) ?: return ""
        val b = parseIsoMs(endIso) ?: return ""
        val diffMin = ((b - a) / 60000L)
        if (diffMin <= 0L) return ""
        val days = diffMin / 1440L
        val hrs = (diffMin % 1440L) / 60L
        val mins = diffMin % 60L
        return buildString {
            if (days > 0L) append("${days}d ")
            if (hrs > 0L) append("${hrs}h ")
            if (mins > 0L || (days == 0L && hrs == 0L)) append("${mins}m")
        }.trim()
    }

    private fun parsePat(sec: ByteArray, len: Int) {
        if ((sec[0].toInt() and 0xFF) != 0x00 || !MpegCrc32.verify(sec, len)) return
        val newTsid = ((sec[3].toInt() and 0xFF) shl 8) or (sec[4].toInt() and 0xFF)
        tsid = newTsid
        currentTsid = newTsid
        val payloadEnd = len - 4
        var idx = 8
        var changed = false
        while (idx + 4 <= payloadEnd) {
            val prog = ((sec[idx].toInt() and 0xFF) shl 8) or (sec[idx + 1].toInt() and 0xFF)
            val pid = ((sec[idx + 2].toInt() and 0x1F) shl 8) or (sec[idx + 3].toInt() and 0xFF)
            if (prog != 0 && progToPmt[prog] != pid) {
                progToPmt[prog] = pid
                pmtToProg[pid] = prog
                changed = true
            }
            idx += 4
        }
        if (changed) publishSnapshot()
    }

    private fun parsePmt(sec: ByteArray, len: Int, pmtPid: Int) {
        if ((sec[0].toInt() and 0xFF) != 0x02 || !MpegCrc32.verify(sec, len)) return
        val prog = ((sec[3].toInt() and 0xFF) shl 8) or (sec[4].toInt() and 0xFF)
        val pcrPid = ((sec[8].toInt() and 0x1F) shl 8) or (sec[9].toInt() and 0xFF)
        val progInfoLen = ((sec[10].toInt() and 0x0F) shl 8) or (sec[11].toInt() and 0xFF)
        var idx = 12 + progInfoLen
        val payloadEnd = len - 4
        val esPids = HashSet<Int>()
        if (pcrPid in 1..0x1FFE) esPids.add(pcrPid)
        var vCodec = ""
        var aCodec = ""

        while (idx + 5 <= payloadEnd) {
            val stType = sec[idx].toInt() and 0xFF
            val esPid = ((sec[idx + 1].toInt() and 0x1F) shl 8) or (sec[idx + 2].toInt() and 0xFF)
            val esInfoLen = ((sec[idx + 3].toInt() and 0x0F) shl 8) or (sec[idx + 4].toInt() and 0xFF)
            if (esPid in 1..0x1FFE) esPids.add(esPid)
            when (stType) {
                0x01, 0x02 -> if (vCodec.isEmpty()) vCodec = "MPEG-2"
                0x1B -> if (vCodec.isEmpty()) vCodec = "H.264"
                0x24 -> if (vCodec.isEmpty()) vCodec = "HEVC"
                0x81 -> if (aCodec.isEmpty()) aCodec = "AC-3"
                0x87 -> if (aCodec.isEmpty()) aCodec = "E-AC-3"
                0x0F, 0x11 -> if (aCodec.isEmpty()) aCodec = "AAC"
                0x03, 0x04 -> if (aCodec.isEmpty()) aCodec = "MP2"
            }
            idx += 5 + esInfoLen
        }

        val tvct = tvctNames[prog]
        pmtDetails[prog] = SubchannelInfo(
            programNumber = prog,
            major = tvct?.first ?: 0,
            minor = tvct?.second ?: 0,
            shortName = tvct?.third ?: "",
            pmtPid = pmtPid,
            pcrPid = pcrPid,
            elementaryPids = esPids,
            videoCodec = vCodec,
            audioCodec = aCodec
        )
        publishSnapshot()
    }

    private fun parsePsip(sec: ByteArray, len: Int) {
        val tableId = sec[0].toInt() and 0xFF
        if (!MpegCrc32.verify(sec, len)) return
        when (tableId) {
            0xC7 -> parseMgt(sec, len)
            0xC8, 0xC9 -> parseTvct(sec, len)
            0xD8 -> parseScte18Eas(sec, len)
        }
    }

    private fun parseMgt(sec: ByteArray, len: Int) {
        if (len < 15) return
        val end = len - 4
        val count = ((sec[9].toInt() and 0xFF) shl 8) or (sec[10].toInt() and 0xFF)
        var idx = 11
        for (i in 0 until count) {
            if (idx + 11 > end) break
            val tType = ((sec[idx].toInt() and 0xFF) shl 8) or (sec[idx + 1].toInt() and 0xFF)
            val tPid = ((sec[idx + 2].toInt() and 0x1F) shl 8) or (sec[idx + 3].toInt() and 0xFF)
            val descLen = ((sec[idx + 9].toInt() and 0x0F) shl 8) or (sec[idx + 10].toInt() and 0xFF)
            if (tPid in 1..0x1FFE) {
                if (tType in 0x0100..0x0103) eitPids.add(tPid)
                else if (tType in 0x0200..0x0203) ettPids.add(tPid)
            }
            idx += 11 + descLen
        }
    }

    private fun parseTvct(sec: ByteArray, len: Int) {
        if (len < 14) return
        val end = len - 4
        val numChannels = sec[9].toInt() and 0xFF
        var idx = 10
        var changed = false
        for (c in 0 until numChannels) {
            if (idx + 32 > end) break
            val sb = StringBuilder()
            var ci = idx
            while (ci < idx + 14) {
                val ch = ((sec[ci].toInt() and 0xFF) shl 8) or (sec[ci + 1].toInt() and 0xFF)
                if (ch in 0x20..0x7E) sb.append(ch.toChar())
                ci += 2
            }
            val w0 = ((sec[idx + 14].toInt() and 0xFF) shl 8) or (sec[idx + 15].toInt() and 0xFF)
            val w1 = ((sec[idx + 15].toInt() and 0xFF) shl 8) or (sec[idx + 16].toInt() and 0xFF)
            val major = (w0 ushr 2) and 0x03FF
            val minor = w1 and 0x03FF
            val prog = ((sec[idx + 24].toInt() and 0xFF) shl 8) or (sec[idx + 25].toInt() and 0xFF)
            val sourceId = ((sec[idx + 28].toInt() and 0xFF) shl 8) or (sec[idx + 29].toInt() and 0xFF)
            val descLen = ((sec[idx + 30].toInt() and 0x03) shl 8) or (sec[idx + 31].toInt() and 0xFF)
            val call = sb.toString().trim()
            if (prog > 0) {
                val next = Triple(major, minor, call)
                if (tvctNames[prog] != next) {
                    tvctNames[prog] = next
                    changed = true
                }
                if (sourceId > 0) {
                    progToSourceId[prog] = sourceId
                    val label = if (major > 0) "$major.$minor ${call.ifEmpty { "Ch $major" }}" else call
                    if (label.isNotEmpty()) sourceIdToLabel[sourceId] = label
                }
            }
            idx += 32 + descLen
        }
        if (changed) publishSnapshot()
    }

    private fun epgKey(sourceId: Int, eventId: Int): Long = ((sourceId.toLong() and 0xFFFFL) shl 16) or (eventId.toLong() and 0x3FFFL)

    private fun parseEit(sec: ByteArray, len: Int) {
        if ((sec[0].toInt() and 0xFF) != 0xCB || len < 14 || !MpegCrc32.verify(sec, len)) return
        val sourceId = ((sec[3].toInt() and 0xFF) shl 8) or (sec[4].toInt() and 0xFF)
        val numEvents = sec[9].toInt() and 0xFF
        val end = len - 4
        var idx = 10
        val gpsEpochOffsetSec = 315_964_800L - 18L // GPS epoch (Jan 6 1980) -> Unix UTC
        val nowMs = System.currentTimeMillis()

        for (i in 0 until numEvents) {
            if (idx + 10 > end) break
            val eventId = ((sec[idx].toInt() and 0x3F) shl 8) or (sec[idx + 1].toInt() and 0xFF)
            val gpsSec = ((sec[idx + 2].toLong() and 0xFF) shl 24) or
                ((sec[idx + 3].toLong() and 0xFF) shl 16) or
                ((sec[idx + 4].toLong() and 0xFF) shl 8) or
                (sec[idx + 5].toLong() and 0xFF)
            val durSec = ((sec[idx + 6].toInt() and 0x0F) shl 16) or
                ((sec[idx + 7].toInt() and 0xFF) shl 8) or
                (sec[idx + 8].toInt() and 0xFF)
            val titleLen = sec[idx + 9].toInt() and 0xFF
            idx += 10
            if (idx + titleLen + 2 > end) break
            val title = AtscMssDecoder.decode(sec, idx, titleLen)
            idx += titleLen
            val descLen = ((sec[idx].toInt() and 0x0F) shl 8) or (sec[idx + 1].toInt() and 0xFF)
            idx += 2 + descLen

            val startMs = (gpsSec + gpsEpochOffsetSec) * 1000L
            val endMs = startMs + durSec.toLong() * 1000L
            if (title.isNotEmpty() && endMs > nowMs - 10 * 60_000L) {
                val key = epgKey(sourceId, eventId)
                val desc = epgDescByKey[key] ?: ""
                val lbl = sourceIdToLabel[sourceId] ?: ""
                val ev = EpgEvent(sourceId, eventId, lbl, startMs, durSec, title, desc)
                val prev = epgEvents[key]
                if (prev == null || prev.title != title || prev.startTimeMs != startMs || prev.description != desc) {
                    epgEvents[key] = ev
                    epgDirty = true
                }
            }
        }
    }

    private fun parseEtt(sec: ByteArray, len: Int) {
        if ((sec[0].toInt() and 0xFF) != 0xCC || len < 18 || !MpegCrc32.verify(sec, len)) return
        val end = len - 4
        val etmId = ((sec[9].toLong() and 0xFF) shl 24) or
            ((sec[10].toLong() and 0xFF) shl 16) or
            ((sec[11].toLong() and 0xFF) shl 8) or
            (sec[12].toLong() and 0xFF)
        val etmType = (etmId and 0x03L).toInt()
        if (etmType != 0x02) return // Event ETM only
        val sourceId = ((etmId ushr 16) and 0xFFFFL).toInt()
        val eventId = ((etmId ushr 2) and 0x3FFFL).toInt()
        val desc = AtscMssDecoder.decode(sec, 13, end - 13)
        if (desc.isNotEmpty()) {
            val key = epgKey(sourceId, eventId)
            if (epgDescByKey[key] != desc) {
                epgDescByKey[key] = desc
                epgEvents[key]?.let { epgEvents[key] = it.copy(description = desc) }
                epgDirty = true
            }
        }
    }

    private fun parseScte18Eas(sec: ByteArray, len: Int) {
        val end = len - 4
        if (end < 15) return
        val eventId = ((sec[9].toInt() and 0xFF) shl 8) or (sec[10].toInt() and 0xFF)
        if (!seenEasIds.add(eventId)) return

        val orig = buildString {
            for (i in 11..13) {
                val ch = sec[i].toInt() and 0xFF
                if (ch in 0x20..0x7E) append(ch.toChar())
            }
        }.ifEmpty { "EAS" }

        var idx = 14
        val evCodeLen = sec[idx].toInt() and 0xFF
        idx++
        val evCode = if (idx + evCodeLen <= end) {
            val s = buildString {
                for (i in idx until idx + evCodeLen) {
                    val ch = sec[i].toInt() and 0xFF
                    if (ch in 0x20..0x7E) append(ch.toChar())
                }
            }
            idx += evCodeLen
            s
        } else ""

        val descText = if (idx < end) {
            val natureLen = sec[idx].toInt() and 0xFF
            idx++
            val sliceEnd = minOf(end, idx + natureLen)
            buildString {
                for (i in idx until sliceEnd) {
                    val ch = sec[i].toInt() and 0xFF
                    if (ch in 0x20..0x7E) append(ch.toChar())
                }
            }.trim()
        } else ""

        onEasAlert(
            EasAlert(
                eventId = eventId,
                originator = orig,
                eventCode = evCode.ifEmpty { "ALT" },
                text = descText,
                timestampMs = System.currentTimeMillis(),
                isRealAlert = true,
                dedupeKey = "SCTE-$orig-$evCode-$eventId",
                source = "SCTE-18",
                messageType = evCode.ifEmpty { "ALT" },
                urls = extractUrls(descText)
            )
        )
    }

    private fun publishSnapshot() {
        val list = progToPmt.entries.map { (prog, pmtPid) ->
            val pmt = pmtDetails[prog]
            val tvct = tvctNames[prog]
            if (pmt != null) {
                pmt.copy(
                    major = tvct?.first ?: pmt.major,
                    minor = tvct?.second ?: pmt.minor,
                    shortName = tvct?.third ?: pmt.shortName
                )
            } else {
                SubchannelInfo(
                    programNumber = prog,
                    major = tvct?.first ?: 0,
                    minor = tvct?.second ?: 0,
                    shortName = tvct?.third ?: "",
                    pmtPid = pmtPid,
                    pcrPid = 0,
                    elementaryPids = emptySet(),
                    videoCodec = "",
                    audioCodec = ""
                )
            }
        }.sortedWith(compareBy({ if (it.major > 0) it.major else 999 }, { it.minor }, { it.programNumber }))

        val map = list.associateBy { it.programNumber }
        subchannelSnapshot = list
        programByNumber = map

        val key = list.joinToString("|") { "${it.programNumber}:${it.major}.${it.minor}:${it.shortName}:${it.videoCodec}:${it.audioCodec}:${it.elementaryPids.size}" }
        if (key != lastPublishedKey) {
            lastPublishedKey = key
            onSubchannels(list)
        }
    }

    companion object {
        /** Build a spec-valid 188-byte MPEG-TS PAT containing only one program for clean VLC subchannel playback */
        fun buildSingleProgramPat(tsid: Int, programNumber: Int, pmtPid: Int, cc: Int): ByteArray {
            val pkt = ByteArray(188) { 0xFF.toByte() }
            pkt[0] = 0x47
            pkt[1] = 0x40
            pkt[2] = 0x00
            pkt[3] = (0x10 or (cc and 0x0F)).toByte()
            pkt[4] = 0x00 // pointer_field

            val secStart = 5
            pkt[secStart] = 0x00 // table_id = PAT
            pkt[secStart + 1] = 0xB0.toByte()
            pkt[secStart + 2] = 0x0D // section_length = 13 bytes
            pkt[secStart + 3] = ((tsid ushr 8) and 0xFF).toByte()
            pkt[secStart + 4] = (tsid and 0xFF).toByte()
            pkt[secStart + 5] = 0xC1.toByte() // version 0, current_next = 1
            pkt[secStart + 6] = 0x00 // section_number
            pkt[secStart + 7] = 0x00 // last_section_number
            pkt[secStart + 8] = ((programNumber ushr 8) and 0xFF).toByte()
            pkt[secStart + 9] = (programNumber and 0xFF).toByte()
            pkt[secStart + 10] = (0xE0 or ((pmtPid ushr 8) and 0x1F)).toByte()
            pkt[secStart + 11] = (pmtPid and 0xFF).toByte()

            val crc = MpegCrc32.compute(pkt, secStart, 12)
            pkt[secStart + 12] = ((crc ushr 24) and 0xFF).toByte()
            pkt[secStart + 13] = ((crc ushr 16) and 0xFF).toByte()
            pkt[secStart + 14] = ((crc ushr 8) and 0xFF).toByte()
            pkt[secStart + 15] = (crc and 0xFF).toByte()
            return pkt
        }
    }
}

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
                    pos = maxOf(pos, len - (needed - 1))
                    break
                }
                pos = found
                locked = true
            }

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

object TvctScanner {
    fun scanChannelIdentity(
        tuner: DualHdTuner,
        tunerIndex: Int,
        epIn: UsbEndpoint,
        conn: UsbDeviceConnection,
        rfChannel: Int,
        centerMHz: Int
    ): KnoxvilleStation {
        val aligner = TsSyncAligner()
        val buf = ByteArray(16384)
        var tvctBuf = ByteArray(0)
        var foundStation: KnoxvilleStation? = null
        val deadline = System.currentTimeMillis() + 1400L

        try {
            tuner.setTsCapture(tunerIndex, false)
            tuner.setTsCapture(tunerIndex, true)
            while (System.currentTimeMillis() < deadline && foundStation == null) {
                val n = conn.bulkTransfer(epIn, buf, buf.size, 300)
                if (n <= 0) continue
                aligner.push(buf, n) { aligned, off, len ->
                    var p = off
                    while (p + 188 <= off + len && foundStation == null) {
                        val pid = ((aligned[p + 1].toInt() and 0x1F) shl 8) or (aligned[p + 2].toInt() and 0xFF)
                        if (pid == 0x1FFB) {
                            val pusi = (aligned[p + 1].toInt() and 0x40) != 0
                            val afc = (aligned[p + 3].toInt() ushr 4) and 0x03
                            if (afc == 1 || afc == 3) {
                                var pOff = p + 4
                                if (afc == 3) pOff += 1 + (aligned[p + 4].toInt() and 0xFF)
                                if (pOff < p + 188) {
                                    if (pusi) {
                                        val ptr = aligned[pOff].toInt() and 0xFF
                                        pOff += 1 + ptr
                                        tvctBuf = ByteArray(0)
                                    }
                                    if (pOff < p + 188) {
                                        val chunk = aligned.copyOfRange(pOff, p + 188)
                                        tvctBuf = if (tvctBuf.isEmpty()) chunk else tvctBuf + chunk
                                        if (tvctBuf.size >= 44 && (tvctBuf[0].toInt() and 0xFF) == 0xC8) {
                                            val secLen = ((tvctBuf[1].toInt() and 0x0F) shl 8) or (tvctBuf[2].toInt() and 0xFF)
                                            if (tvctBuf.size >= 3 + secLen && (tvctBuf[9].toInt() and 0xFF) > 0) {
                                                val nameChars = StringBuilder()
                                                var ci = 10
                                                while (ci < 24) {
                                                    val ch = ((tvctBuf[ci].toInt() and 0xFF) shl 8) or (tvctBuf[ci + 1].toInt() and 0xFF)
                                                    if (ch in 0x20..0x7E) nameChars.append(ch.toChar())
                                                    ci += 2
                                                }
                                                val w0 = ((tvctBuf[24].toInt() and 0xFF) shl 8) or (tvctBuf[25].toInt() and 0xFF)
                                                val major = (w0 ushr 2) and 0x03FF
                                                val callsign = nameChars.toString().trim().ifEmpty { "RF $rfChannel" }
                                                if (major in 1..99) {
                                                    foundStation = KnoxvilleStation(major, callsign, "OTA", rfChannel, centerMHz)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        p += 188
                    }
                }
            }
        } catch (_: Exception) {
        } finally {
            try { tuner.setTsCapture(tunerIndex, false) } catch (_: Exception) {}
        }

        return foundStation ?: KnoxvilleStation(rfChannel, "RF $rfChannel", "OTA", rfChannel, centerMHz)
    }
}

/**
 * High-throughput live MPEG-TS server on http://127.0.0.1:8080:
 * - /live.ts           -> full ATSC 1.0 mux
 * - /prog/<num>.ts     -> filtered single subchannel with synthesized 1-program PAT
 * - /playlist.m3u      -> live #EXTM3U playlist of discovered subchannels
 */
class LiveTsServer(val port: Int = 8080) {
    companion object {
        private const val USB_BUF_SIZE = 16384
        private const val USB_QUEUE_DEPTH = 16
        private const val RING_PACKETS = 88000 // 16.54 MB (~6.8 s of ATSC 1.0)
        private const val RING_SIZE = RING_PACKETS * 188
        private const val ATSC_BYTES_PER_SEC = 2_424_000L
        private const val PAT_SCAN_LIMIT = 188 * 2048
    }

    @Volatile var leadInSeconds: Int = 5

    val streamUrl: String get() = "http://127.0.0.1:$port/live.ts"
    val playlistUrl: String get() = "http://127.0.0.1:$port/playlist.m3u"
    fun programUrl(programNumber: Int): String = "http://127.0.0.1:$port/prog/$programNumber.ts"

    private val lifecycleLock = Any()
    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private var activeClient: Socket? = null
    private var usbThread: Thread? = null
    private var httpThread: Thread? = null
    private var statsThread: Thread? = null
    private var activeTuner: DualHdTuner? = null
    private var activeTunerIndex: Int = 0
    private var psiMonitor: TsPsiMonitor? = null

    private val ringLock = Object()
    private val ring = ByteArray(RING_SIZE)
    private var ringWritePos = 0L
    private var ringDroppedBytes = 0L
    private var lastRawBytes = AtomicLong(0L)
    private val clientConnected = AtomicBoolean(false)
    private val clientGeneration = AtomicInteger(0)
    @Volatile private var readerMode = "UsbRequest x16"
    @Volatile var currentStationTitle: String = "DualHD Live"

    fun setWarnRecording(enabled: Boolean) {
        psiMonitor?.recordWarnEnabled = enabled
    }

    fun clearWarnRecording() {
        psiMonitor?.clearWarnRecording()
    }

    fun getWarnRecordingBytes(): ByteArray = psiMonitor?.getWarnRecordingBytes() ?: ByteArray(0)

    fun getWarnStatus(): WarnStatus = psiMonitor?.getWarnStatusSnapshot()
        ?: WarnStatus(0L, 0L, 0L, 0L, 0L, 0L, 0, false, "")

    fun start(
        tuner: DualHdTuner,
        tunerIndex: Int,
        epIn: UsbEndpoint,
        conn: UsbDeviceConnection,
        stationTitle: String,
        onStatus: (String) -> Unit,
        onStats: ((LiveStats) -> Unit)? = null,
        onSubchannels: ((List<SubchannelInfo>) -> Unit)? = null,
        onEasAlert: ((EasAlert) -> Unit)? = null,
        onEpgBatch: ((List<EpgEvent>) -> Unit)? = null,
        onWarnUpdate: ((WarnStatus) -> Unit)? = null,
        preferBulkTransfer: Boolean = false,
        pktSize: Int = 0x40
    ) = synchronized(lifecycleLock) {
        stopInternal()
        running.set(true)
        currentStationTitle = stationTitle
        activeTuner = tuner
        activeTunerIndex = tunerIndex
        lastRawBytes.set(0L)
        synchronized(ringLock) {
            ringWritePos = 0L
            ringDroppedBytes = 0L
        }
        val aligner = TsSyncAligner()
        val psi = TsPsiMonitor(
            onSubchannels = { list -> onSubchannels?.invoke(list) },
            onEasAlert = { alert -> onEasAlert?.invoke(alert) },
            onEpgBatch = { batch -> onEpgBatch?.invoke(batch) },
            onWarnUpdate = { st -> onWarnUpdate?.invoke(st) }
        )
        psiMonitor = psi

        try {
            if (tunerIndex == 1 && tuner.t1UseAlt1) {
                tuner.setInterfaceAlt(0, 1)
            }
            tuner.setTsCaptureWithPktSize(tunerIndex, false, pktSize)
            tuner.setTsCaptureWithPktSize(tunerIndex, true, pktSize)
        } catch (_: Exception) {}

        usbThread = thread(name = "DualHdUsbReader-$port", isDaemon = true) {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_DISPLAY)
            runUsbLoop(epIn, conn, aligner, psi, preferBulkTransfer, onStatus)
        }

        httpThread = thread(name = "DualHdLiveHttp-$port", isDaemon = true) {
            try {
                val ss = ServerSocket()
                ss.reuseAddress = true
                ss.bind(InetSocketAddress(InetAddress.getByName("127.0.0.1"), port))
                serverSocket = ss
                onStatus("Ready — tap Watch in Player!")

                while (running.get()) {
                    val client = try { ss.accept() } catch (_: Exception) { break }
                    val gen = clientGeneration.incrementAndGet()
                    thread(name = "DualHdHttpClient-$gen", isDaemon = true) {
                        serveClient(client, gen, psi, onStatus)
                    }
                }
            } catch (e: Exception) {
                if (running.get()) onStatus("HTTP error: ${e.message}")
            }
        }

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

    private fun drainAndCloseRequests(
        conn: UsbDeviceConnection,
        requests: ArrayList<UsbRequest>,
        inFlight: BooleanArray
    ) {
        for (i in requests.indices) {
            if (inFlight[i]) {
                try { requests[i].cancel() } catch (_: Exception) {}
            }
        }
        val deadline = System.currentTimeMillis() + 600L
        while (inFlight.any { it } && System.currentTimeMillis() < deadline) {
            val done = try {
                conn.requestWait(80)
            } catch (_: TimeoutException) {
                continue
            } catch (_: Exception) {
                break
            } ?: break
            val idx = done.clientData as? Int
            if (idx != null && idx in inFlight.indices) {
                inFlight[idx] = false
            }
        }
        for (req in requests) {
            try { req.close() } catch (_: Exception) {}
        }
        requests.clear()
    }

    private fun runUsbLoop(
        epIn: UsbEndpoint,
        conn: UsbDeviceConnection,
        aligner: TsSyncAligner,
        psi: TsPsiMonitor,
        preferBulkTransfer: Boolean,
        onStatus: (String) -> Unit
    ) {
        val requests = ArrayList<UsbRequest>(USB_QUEUE_DEPTH)
        val buffers = ArrayList<ByteBuffer>(USB_QUEUE_DEPTH)
        val inFlight = BooleanArray(USB_QUEUE_DEPTH)
        val copyBuf = ByteArray(USB_BUF_SIZE)
        var useAsync = !preferBulkTransfer

        try {
            // Android UsbDeviceConnection.requestWait() is connection-global (not per-endpoint).
            // The secondary tuner uses synchronous bulkTransfer() (USBDEVFS_BULK), which is strictly
            // endpoint-isolated in the Linux kernel and never collides with T0's UsbRequest queue.
            if (useAsync) {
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
                    inFlight[i] = true
                    requests.add(req)
                    buffers.add(buf)
                }
            }

            if (useAsync && requests.isNotEmpty()) {
                readerMode = "UsbRequest x${requests.size}"
                while (running.get()) {
                    val completed = try {
                        conn.requestWait(200)
                    } catch (_: TimeoutException) {
                        continue
                    } catch (e: Exception) {
                        if (running.get()) onStatus("USB read error: ${e.message}")
                        break
                    } ?: continue

                    if (completed.endpoint != epIn) continue
                    val idx = (completed.clientData as? Int) ?: continue
                    if (idx !in buffers.indices) continue
                    inFlight[idx] = false

                    if (!running.get()) break

                    val buf = buffers[idx]
                    val readLen = buf.position()
                    if (readLen > 0) {
                        buf.flip()
                        buf.get(copyBuf, 0, readLen)
                    }

                    buf.clear()
                    if (!completed.queue(buf)) {
                        if (running.get()) onStatus("USB re-queue failed — switching to fallback")
                        useAsync = false
                        break
                    }
                    inFlight[idx] = true

                    if (readLen > 0) {
                        lastRawBytes.addAndGet(readLen.toLong())
                        aligner.push(copyBuf, readLen) { aligned, off, len ->
                            pushRing(aligned, off, len)
                            psi.inspectAligned(aligned, off, len)
                        }
                    }
                }
            }

            if (requests.isNotEmpty()) {
                drainAndCloseRequests(conn, requests, inFlight)
            }

            if (!useAsync && running.get()) {
                val bulkBuf = ByteArray(32768)
                val epHex = (epIn.address and 0xFF).toString(16).uppercase()
                readerMode = "BulkSync 32KB (EP 0x$epHex)"
                while (running.get()) {
                    val n = conn.bulkTransfer(epIn, bulkBuf, bulkBuf.size, 250)
                    if (n > 0) {
                        lastRawBytes.addAndGet(n.toLong())
                        aligner.push(bulkBuf, n) { aligned, off, len ->
                            pushRing(aligned, off, len)
                            psi.inspectAligned(aligned, off, len)
                        }
                    } else if (n < 0 && running.get()) {
                        try { Thread.sleep(5) } catch (_: InterruptedException) { break }
                    }
                }
            }
        } finally {
            if (requests.isNotEmpty()) {
                drainAndCloseRequests(conn, requests, inFlight)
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

    private fun writePlaylist(out: OutputStream, psi: TsPsiMonitor, isHead: Boolean) {
        val subs = psi.subchannelSnapshot
        val body = buildString {
            append("#EXTM3U\r\n")
            if (subs.isEmpty()) {
                append("#EXTINF:-1,$currentStationTitle\r\n")
                append(streamUrl).append("\r\n")
            } else {
                subs.forEach { s ->
                    val codec = if (s.codecSummary.isNotEmpty()) " (${s.codecSummary})" else ""
                    append("#EXTINF:-1,${s.displayTitle}$codec\r\n")
                    append(programUrl(s.programNumber)).append("\r\n")
                }
            }
        }.toByteArray(Charsets.UTF_8)

        val headers = ("HTTP/1.1 200 OK\r\n" +
            "Content-Type: audio/x-mpegurl; charset=utf-8\r\n" +
            "Content-Length: ${body.size}\r\n" +
            "Cache-Control: no-cache, no-store\r\n" +
            "Connection: close\r\n\r\n").toByteArray(Charsets.UTF_8)
        out.write(headers)
        if (!isHead) out.write(body)
        out.flush()
    }

    private fun serveClient(client: Socket, gen: Int, psi: TsPsiMonitor, onStatus: (String) -> Unit) {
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
            val parts = firstLine.split(" ")
            val isHead = firstLine.startsWith("HEAD ")
            val path = if (parts.size >= 2) parts[1].substringBefore("?") else "/live.ts"
            val out = client.getOutputStream()

            if (path.contains("favicon", ignoreCase = true)) {
                out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                out.flush()
                return
            }

            if (path == "/playlist.m3u") {
                writePlaylist(out, psi, isHead)
                return
            }

            val progMatch = Regex("^/prog/(\\d+)\\.ts$").matchEntire(path)
            val targetProgram = progMatch?.groupValues?.get(1)?.toIntOrNull()

            out.write(
                ("HTTP/1.1 200 OK\r\n" +
                    "Content-Type: video/mp2t\r\n" +
                    "Accept-Ranges: none\r\n" +
                    "Cache-Control: no-cache, no-store\r\n" +
                    "Connection: close\r\n\r\n").toByteArray()
            )
            out.flush()
            if (isHead) return

            isRealStream = true
            synchronized(ringLock) {
                try { activeClient?.close() } catch (_: Exception) {}
                activeClient = client
            }
            clientConnected.set(true)
            val streamTag = if (targetProgram != null) "Prog $targetProgram" else "Full mux"
            onStatus("Player connected ($streamTag · ${leadInSeconds}s buf)")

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

            val sendBuf = ByteArray(188 * 512)
            val outBuf = ByteArray(188 * 512)
            var patCc = 0
            var cachedProgInfo: SubchannelInfo? = null
            var cachedPatPkt: ByteArray? = null

            while (running.get() && clientGeneration.get() == gen) {
                var toSend = 0
                synchronized(ringLock) {
                    while (running.get() && clientGeneration.get() == gen && readPos >= ringWritePos) {
                        try { ringLock.wait(250) } catch (_: InterruptedException) { break }
                    }
                    if (!running.get() || clientGeneration.get() != gen) return@synchronized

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
                    if (targetProgram == null) {
                        out.write(sendBuf, 0, toSend)
                    } else {
                        val info = psi.programByNumber[targetProgram]
                        if (info == null || info.elementaryPids.isEmpty()) {
                            out.write(sendBuf, 0, toSend)
                        } else {
                            if (cachedProgInfo !== info) {
                                cachedProgInfo = info
                                cachedPatPkt = TsPsiMonitor.buildSingleProgramPat(psi.currentTsid, info.programNumber, info.pmtPid, patCc)
                            }
                            var outPos = 0
                            var inPos = 0
                            while (inPos + 188 <= toSend) {
                                if ((sendBuf[inPos].toInt() and 0xFF) == 0x47) {
                                    val pid = ((sendBuf[inPos + 1].toInt() and 0x1F) shl 8) or (sendBuf[inPos + 2].toInt() and 0xFF)
                                    if (pid == 0x0000) {
                                        val pat = cachedPatPkt!!
                                        pat[3] = (0x10 or (patCc and 0x0F)).toByte()
                                        patCc = (patCc + 1) and 0x0F
                                        System.arraycopy(pat, 0, outBuf, outPos, 188)
                                        outPos += 188
                                    } else if (pid == info.pmtPid || pid == info.pcrPid || info.elementaryPids.contains(pid)) {
                                        System.arraycopy(sendBuf, inPos, outBuf, outPos, 188)
                                        outPos += 188
                                    }
                                }
                                inPos += 188
                            }
                            if (outPos > 0) out.write(outBuf, 0, outPos)
                        }
                    }
                }
            }
        } catch (_: Exception) {
        } finally {
            if (isRealStream && clientGeneration.get() == gen) {
                clientConnected.set(false)
                if (running.get()) {
                    onStatus("Stream ready — tap Watch in Player")
                }
            }
            try { client.close() } catch (_: Exception) {}
        }
    }

    fun stop() = synchronized(lifecycleLock) {
        stopInternal()
    }

    private fun stopInternal() {
        running.set(false)
        clientConnected.set(false)
        clientGeneration.incrementAndGet()
        synchronized(ringLock) { ringLock.notifyAll() }

        try {
            activeTuner?.setTsCapture(activeTunerIndex, false)
        } catch (_: Exception) {}

        try { activeClient?.close() } catch (_: Exception) {}
        activeClient = null
        try { serverSocket?.close() } catch (_: Exception) {}
        serverSocket = null

        usbThread?.let {
            try { it.join(2500) } catch (_: InterruptedException) {}
        }
        usbThread = null
        httpThread?.let {
            try { it.join(600) } catch (_: InterruptedException) {}
        }
        httpThread = null
        statsThread?.interrupt()
        statsThread = null
        activeTuner = null
        psiMonitor = null
    }

    fun openUrl(
        context: Context,
        url: String,
        mimeType: String,
        title: String,
        playerPackage: String
    ) {
        val baseIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.parse(url), mimeType)
            putExtra("title", title)
            putExtra("from_start", false)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (playerPackage == "ASK") {
            context.startActivity(Intent.createChooser(baseIntent, "Watch with…").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        val targetPkg = playerPackage.ifEmpty { "org.videolan.vlc" }
        val targeted = Intent(baseIntent).setPackage(targetPkg)
        try {
            context.startActivity(targeted)
        } catch (_: Exception) {
            context.startActivity(Intent.createChooser(baseIntent, "Watch with…").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
