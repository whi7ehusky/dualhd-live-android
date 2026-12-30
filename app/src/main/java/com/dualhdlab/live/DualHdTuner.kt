package com.dualhdlab.live

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import kotlin.math.log10
import kotlin.math.max

data class DemodStatus(
    val agcLock: Boolean,
    val dagcLock: Boolean,
    val sysLock: Boolean,
    val syncLock: Boolean,
    val neverLock: Int,
    val locked: Boolean,
    val snrDb: Double,
    val reg80: Int,
    val regA6: Int
)

data class TuneReport(
    val tunedFreqHz: Long,
    val rssiDbm: Int,
    val demod: DemodStatus,
    val specInv: Boolean
)

/**
 * Pure-Kotlin driver for Hauppauge WinTV-dualHD ATSC (Model 01595 / 2040:826D).
 * Exact register sequence verified on real EM28174 (0x71) + LGDT3306A + Si2157 hardware.
 */
class DualHdTuner(
    private val device: UsbDevice,
    private val conn: UsbDeviceConnection
) {
    private val claimedIfaces = HashSet<UsbInterface>()
    private val ioLock = Any()
    private val oneByte = ByteArray(1)

    private fun demodAddr(tuner: Int) = if (tuner == 0) 0x59 else 0x0E
    private fun tunerAddr(tuner: Int) = if (tuner == 0) 0x60 else 0x62
    private fun endpointNumber(tuner: Int) = if (tuner == 0) 4 else 5

    fun findBulkInEndpoint(tuner: Int): Pair<UsbInterface, UsbEndpoint>? {
        val targetEp = endpointNumber(tuner)
        for (i in 0 until device.interfaceCount) {
            val iface = device.getInterface(i)
            for (e in 0 until iface.endpointCount) {
                val ep = iface.getEndpoint(e)
                if (ep.direction == UsbConstants.USB_DIR_IN &&
                    ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK &&
                    ep.endpointNumber == targetEp
                ) {
                    return iface to ep
                }
            }
        }
        return null
    }

    fun ensureClaimed(iface: UsbInterface): Boolean = synchronized(ioLock) {
        if (claimedIfaces.contains(iface)) return true
        val ok = conn.claimInterface(iface, true)
        if (ok) claimedIfaces.add(iface)
        return ok
    }

    fun readReg(reg: Int): Int = synchronized(ioLock) {
        val n = conn.controlTransfer(0xC0, 0x00, 0x0000, reg and 0xFFFF, oneByte, 1, 500)
        if (n < 1) throw IllegalStateException("EM28174 readReg 0x${reg.toString(16)} failed ($n)")
        return oneByte[0].toInt() and 0xFF
    }

    fun writeReg(reg: Int, value: Int) = synchronized(ioLock) {
        oneByte[0] = (value and 0xFF).toByte()
        val n = conn.controlTransfer(0x40, 0x00, 0x0000, reg and 0xFFFF, oneByte, 1, 500)
        if (n < 0) throw IllegalStateException("EM28174 writeReg 0x${reg.toString(16)} failed ($n)")
    }

    private fun writeRegBits(reg: Int, value: Int, mask: Int): Int = synchronized(ioLock) {
        val cur = readReg(reg)
        val next = (cur and mask.inv()) or (value and mask)
        writeReg(reg, next)
        return next
    }

    private fun selectI2cBus1() {
        writeReg(0x06, 0x45)
    }

    private fun i2cWrite(addr7: Int, data: ByteArray, stop: Boolean = true): Boolean {
        val req = if (stop) 0x02 else 0x03
        val n = conn.controlTransfer(0x40, req, 0x0000, (addr7 and 0x7F) shl 1, data, data.size, 600)
        val r05 = readReg(0x05)
        return n >= 0 && r05 == 0x00
    }

    private fun i2cRead(addr7: Int, len: Int, stop: Boolean = true): ByteArray? {
        val req = if (stop) 0x02 else 0x03
        val buf = ByteArray(len)
        val n = conn.controlTransfer(0xC0, req, 0x0000, (addr7 and 0x7F) shl 1, buf, len, 600)
        val r05 = readReg(0x05)
        return if (n >= 1 && r05 == 0x00) buf else null
    }

    private fun lgReadReg(addr: Int, reg16: Int): Int {
        val regBytes = byteArrayOf(((reg16 ushr 8) and 0xFF).toByte(), (reg16 and 0xFF).toByte())
        if (!i2cWrite(addr, regBytes, stop = false)) {
            throw IllegalStateException("LGDT3306A 0x${addr.toString(16)} read addr NACK")
        }
        val data = i2cRead(addr, 1, stop = true)
            ?: throw IllegalStateException("LGDT3306A 0x${addr.toString(16)} read data NACK")
        return data[0].toInt() and 0xFF
    }

    private fun lgWriteReg(addr: Int, reg16: Int, value: Int) {
        val payload = byteArrayOf(
            ((reg16 ushr 8) and 0xFF).toByte(),
            (reg16 and 0xFF).toByte(),
            (value and 0xFF).toByte()
        )
        if (!i2cWrite(addr, payload, stop = true)) {
            throw IllegalStateException("LGDT3306A 0x${addr.toString(16)} write 0x${reg16.toString(16)} NACK")
        }
    }

    private fun lgSetBit(addr: Int, reg16: Int, bit: Int, onOff: Boolean): Int {
        val cur = lgReadReg(addr, reg16)
        val mask = 1 shl bit
        val next = if (onOff) (cur or mask) else (cur and mask.inv())
        lgWriteReg(addr, reg16, next)
        return next
    }

    private fun setI2cGate(tuner: Int, enable: Boolean) {
        selectI2cBus1()
        val addr = demodAddr(tuner)
        val cur = lgReadReg(addr, 0x0002)
        val next = if (enable) (cur and 0x7F) else (cur or 0x80)
        lgWriteReg(addr, 0x0002, next)
    }

    private fun <T> withTunerGate(tuner: Int, block: (Int) -> T): T = synchronized(ioLock) {
        setI2cGate(tuner, true)
        return try {
            block(tunerAddr(tuner))
        } finally {
            try { setI2cGate(tuner, false) } catch (_: Exception) {}
        }
    }

    private fun siCmd(addr: Int, cmd: ByteArray, readLen: Int = 1, timeoutMs: Long = 400): ByteArray {
        if (!i2cWrite(addr, cmd, stop = true)) {
            throw IllegalStateException("Si2157 0x${addr.toString(16)} cmd 0x${(cmd[0].toInt() and 0xFF).toString(16)} NACK")
        }
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val resp = i2cRead(addr, readLen, stop = true)
            if (resp != null && resp.isNotEmpty()) {
                val st = resp[0].toInt() and 0xFF
                if ((st and 0x80) != 0) {
                    if ((st and 0x40) != 0) {
                        throw IllegalStateException("Si2157 err status=0x${st.toString(16)}")
                    }
                    return resp
                }
            }
            Thread.sleep(4)
        }
        throw IllegalStateException("Si2157 CTS timeout")
    }

    fun initBridge() = synchronized(ioLock) {
        writeReg(0x80, 0xBF)
        Thread.sleep(100)
        writeReg(0x80, 0xFF)
        Thread.sleep(100)
        writeReg(0x80, 0xDF)
        Thread.sleep(100)
        writeReg(0x80, 0xFF)
        Thread.sleep(100)
        writeReg(0x5F, 0x00)
        Thread.sleep(50)
        selectI2cBus1()
    }

    fun flashSi2157Firmware(tuner: Int, fwBytes: ByteArray, onProgress: (Int, Int) -> Unit): String {
        require(fwBytes.isNotEmpty() && fwBytes.size % 17 == 0) {
            "Invalid firmware size (${fwBytes.size}B). Use dvb-tuner-si2157-a30-01.fw (11645B)."
        }
        return withTunerGate(tuner) { addr ->
            val powerUp = byteArrayOf(
                0xC0.toByte(), 0x00, 0x0C, 0x00, 0x00, 0x01, 0x01, 0x01,
                0x01, 0x01, 0x01, 0x02, 0x00, 0x00, 0x01
            )
            siCmd(addr, powerUp, readLen = 1, timeoutMs = 500)

            val total = fwBytes.size / 17
            var sent = 0
            var off = 0
            while (off < fwBytes.size) {
                val len = fwBytes[off].toInt() and 0xFF
                require(len in 1..16) { "Invalid fw chunk length $len at $off" }
                val chunk = fwBytes.copyOfRange(off + 1, off + 1 + len)
                siCmd(addr, chunk, readLen = 1, timeoutMs = 400)
                sent++
                if (sent % 20 == 0 || sent == total) onProgress(sent, total)
                off += 17
            }

            siCmd(addr, byteArrayOf(0x01, 0x01), readLen = 1, timeoutMs = 500)
            val rev = siCmd(addr, byteArrayOf(0x11), readLen = 10, timeoutMs = 300)
            "${rev[2].toInt().toChar()}.${rev[3].toInt().toChar()}.${rev[4].toInt() and 0xFF}"
        }
    }

    private fun configureLgdt3306a(
        tuner: Int,
        specInv: Boolean,
        mpeg70Override: Int = -1,
        mpeg71Override: Int = -1
    ) = synchronized(ioLock) {
        selectI2cBus1()
        val addr = demodAddr(tuner)

        lgSetBit(addr, 0x0003, 6, false)
        val cur04 = lgReadReg(addr, 0x0004)
        lgWriteReg(addr, 0x0004, (cur04 or 0x80) and 0x0C.inv())
        lgSetBit(addr, 0x0005, 6, false)
        val cur05 = lgReadReg(addr, 0x0005)
        lgWriteReg(addr, 0x0005, (cur05 and 0xC0) or 0x25)
        lgWriteReg(addr, 0x0006, 0x64)

        if (mpeg70Override >= 0 && mpeg71Override >= 0) {
            val cur71 = lgReadReg(addr, 0x0071)
            val cur70 = lgReadReg(addr, 0x0070)
            lgWriteReg(addr, 0x0071, (cur71 and 0x3F) or (mpeg71Override and 0xC0))
            lgWriteReg(addr, 0x0070, (cur70 and 0xE8) or (mpeg70Override and 0x17))
        } else {
            lgSetBit(addr, 0x0071, 7, false)
            lgSetBit(addr, 0x0071, 6, false)
            val cur70 = lgReadReg(addr, 0x0070)
            lgWriteReg(addr, 0x0070, cur70 or 0x10 or 0x04 or 0x02)
        }

        lgWriteReg(addr, 0x0008, 0x80)
        val cur02 = lgReadReg(addr, 0x0002) and 0x0C.inv()
        lgWriteReg(addr, 0x0002, if (specInv) (cur02 or 0x04) else cur02)
        val cur09 = lgReadReg(addr, 0x0009)
        lgWriteReg(addr, 0x0009, (cur09 and 0xE3) or 0x0C)
        lgWriteReg(addr, 0x0010, 0x34)
        lgWriteReg(addr, 0x0011, 0x00)

        lgSetBit(addr, 0x0000, 7, false)
        Thread.sleep(20)
        lgSetBit(addr, 0x0000, 7, true)
        Thread.sleep(20)

        if (tuner == 1 && t1CustomLg.isNotEmpty()) {
            t1CustomLg.forEach { (r, v) ->
                try { lgWriteReg(addr, r, v) } catch (_: Exception) {}
            }
        }
    }

    fun readDemodReg(tuner: Int, reg: Int): Int = synchronized(ioLock) {
        selectI2cBus1()
        lgReadReg(demodAddr(tuner), reg)
    }

    fun writeDemodReg(tuner: Int, reg: Int, value: Int) = synchronized(ioLock) {
        selectI2cBus1()
        lgWriteReg(demodAddr(tuner), reg, value and 0xFF)
    }

    /**
     * Read-modify-write LGDT3306A MPEG-TS output registers:
     * - 0x0071: preserves bits 5..0 (e.g. 0x3D drive/mux/enable bits), updates only bits 7..6
     * - 0x0070: preserves bits 7,6,5,3 (0xE8), updates only bits 4,2,1,0 (0x17)
     */
    fun setMpegOutput(tuner: Int, reg70Mode: Int, reg71Mode: Int): Pair<Int, Int> = synchronized(ioLock) {
        selectI2cBus1()
        val addr = demodAddr(tuner)
        val cur71 = lgReadReg(addr, 0x0071)
        val cur70 = lgReadReg(addr, 0x0070)
        val eff71 = (cur71 and 0x3F) or (reg71Mode and 0xC0)
        val eff70 = (cur70 and 0xE8) or (reg70Mode and 0x17)
        lgWriteReg(addr, 0x0071, eff71)
        lgWriteReg(addr, 0x0070, eff70)
        Pair(eff70, eff71)
    }

    fun restoreMpegOutputRaw(tuner: Int, raw70: Int, raw71: Int) = synchronized(ioLock) {
        selectI2cBus1()
        val addr = demodAddr(tuner)
        lgWriteReg(addr, 0x0071, raw71 and 0xFF)
        lgWriteReg(addr, 0x0070, raw70 and 0xFF)
    }

    fun readDemodStatus(tuner: Int): DemodStatus = synchronized(ioLock) {
        selectI2cBus1()
        val addr = demodAddr(tuner)
        val r80 = lgReadReg(addr, 0x0080)
        val rA6 = lgReadReg(addr, 0x00A6)
        val mse = (lgReadReg(addr, 0x00EC) shl 8) or lgReadReg(addr, 0x00ED)
        val pwr = (lgReadReg(addr, 0x00E8) shl 8) or lgReadReg(addr, 0x00E9)
        val snrDb = if (mse > 0 && pwr > 0) max(0.0, 10.0 * log10(pwr.toDouble() / mse.toDouble())) else 0.0
        val agc = (r80 and 0x40) != 0
        val dagc = (r80 and 0x20) != 0
        val sys = (r80 and 0x10) != 0
        val sync = (rA6 and 0x80) != 0
        return DemodStatus(agc, dagc, sys, sync, r80 and 0x03, sync || sys, snrDb, r80, rA6)
    }

    fun setLed(tuner: Int, on: Boolean) = synchronized(ioLock) {
        val mask = if (tuner == 0) 0x02 else 0x08
        writeRegBits(0x80, if (on) 0x00 else mask, mask)
    }

    @Volatile var t1BridgeR5c: Int = -1
    @Volatile var t1BridgeR5f: Int = -1
    @Volatile var t1BridgeR50: Int = -1
    @Volatile var t1BridgeR0d: Int = -1
    @Volatile var t1CustomEm: List<Pair<Int, Int>> = emptyList()
    @Volatile var t1CustomLg: List<Pair<Int, Int>> = emptyList()
    @Volatile var t1UseAlt1: Boolean = false

    fun setTsCaptureWithPktSize(tuner: Int, enable: Boolean, pktSize: Int = 0x40) = synchronized(ioLock) {
        val pktReg = if (tuner == 0) 0x5D else 0x5E
        val capMask = if (tuner == 0) 0x01 else 0x10
        val filterMask = if (tuner == 0) 0x02 else 0x20
        if (enable) {
            if (tuner == 1) {
                if (t1BridgeR0d >= 0) writeReg(0x0D, t1BridgeR0d and 0xFF)
                if (t1BridgeR50 >= 0) writeReg(0x50, t1BridgeR50 and 0xFF)
                if (t1BridgeR5c >= 0) writeReg(0x5C, t1BridgeR5c and 0xFF)
                // Apply any non-0x5F custom overrides first
                t1CustomEm.filter { it.first != 0x5F }.forEach { (r, v) ->
                    try { writeReg(r, v and 0xFF) } catch (_: Exception) {}
                }
            }
            if (tuner != 1 || t1CustomEm.none { it.first == 0x5E }) {
                writeReg(pktReg, pktSize and 0xFF)
            }
        }
        val custom5f = if (tuner == 1 && enable) t1CustomEm.lastOrNull { it.first == 0x5F }?.second else null
        if (custom5f != null) {
            val cur5f = readReg(0x5F)
            val keepT0 = cur5f and 0x03
            writeReg(0x5F, (custom5f and 0xFC) or keepT0)
        } else if (tuner == 1 && enable && t1BridgeR5f >= 0) {
            val cur5f = readReg(0x5F)
            val keepT0 = cur5f and 0x03
            writeReg(0x5F, (t1BridgeR5f and 0xFC) or keepT0)
        } else {
            writeRegBits(0x5F, if (enable) capMask else 0x00, capMask or filterMask)
        }
    }

    fun setTsCapture(tuner: Int, enable: Boolean) = setTsCaptureWithPktSize(tuner, enable, 0x40)

    fun dumpDiagSnapshot(): String = synchronized(ioLock) {
        val sb = StringBuilder()
        val bridgeRegs = intArrayOf(
            0x06, 0x0A, 0x0B, 0x0C, 0x0D, 0x0E, 0x0F, 0x10, 0x11, 0x12,
            0x20, 0x26, 0x27, 0x28, 0x29,
            0x50, 0x51, 0x52, 0x53, 0x54, 0x55, 0x56, 0x57, 0x58, 0x59, 0x5A, 0x5B,
            0x5C, 0x5D, 0x5E, 0x5F, 0x80
        )
        sb.append("EM28xx:")
        bridgeRegs.forEach { r ->
            val v = try { readReg(r).toString(16).uppercase().padStart(2, '0') } catch (_: Exception) { "--" }
            sb.append(" ").append(r.toString(16).uppercase().padStart(2, '0')).append("=").append(v)
        }
        sb.append("\n")
        selectI2cBus1()
        val lgRegs = intArrayOf(0x0000, 0x0001, 0x0002, 0x0008, 0x0070, 0x0071, 0x0072, 0x0073, 0x0074, 0x0075, 0x0076, 0x0080, 0x00A6)
        for (ti in 0..1) {
            val addr = demodAddr(ti)
            sb.append("T").append(ti).append(" (0x").append(addr.toString(16).uppercase().padStart(2, '0')).append("):")
            lgRegs.forEach { r ->
                val v = try { lgReadReg(addr, r).toString(16).uppercase().padStart(2, '0') } catch (_: Exception) { "--" }
                sb.append(" ").append(r.toString(16).uppercase().padStart(2, '0')).append("=").append(v)
            }
            sb.append("\n")
        }
        sb.append("USB IF/EP:\n")
        for (i in 0 until device.interfaceCount) {
            val iface = device.getInterface(i)
            sb.append("  IF").append(iface.id).append(" alt").append(iface.alternateSetting).append(":")
            for (e in 0 until iface.endpointCount) {
                val ep = iface.getEndpoint(e)
                val dir = if (ep.direction == UsbConstants.USB_DIR_IN) "IN" else "OUT"
                val typ = when (ep.type) {
                    UsbConstants.USB_ENDPOINT_XFER_BULK -> "BULK"
                    UsbConstants.USB_ENDPOINT_XFER_ISOC -> "ISOC"
                    UsbConstants.USB_ENDPOINT_XFER_INT -> "INT"
                    else -> "CTRL"
                }
                sb.append(" 0x").append((ep.address and 0xFF).toString(16).uppercase())
                    .append("(").append(dir).append("/").append(typ).append("/").append(ep.maxPacketSize).append(")")
            }
            sb.append("\n")
        }
        sb.toString().trimEnd()
    }

    fun findAltInterface(ifaceId: Int, altSetting: Int): UsbInterface? {
        for (i in 0 until device.interfaceCount) {
            val iface = device.getInterface(i)
            if (iface.id == ifaceId && iface.alternateSetting == altSetting) return iface
        }
        return null
    }

    fun setInterfaceAlt(ifaceId: Int, altSetting: Int): Boolean = synchronized(ioLock) {
        val target = findAltInterface(ifaceId, altSetting) ?: return false
        return try { conn.setInterface(target) } catch (_: Exception) { false }
    }

    fun readRegBlock256(): IntArray = synchronized(ioLock) {
        val out = IntArray(256) { -1 }
        for (r in 0..255) {
            out[r] = try { readReg(r) } catch (_: Exception) { -1 }
        }
        out
    }

    fun readDemodBlock256(tuner: Int): IntArray = synchronized(ioLock) {
        selectI2cBus1()
        val addr = demodAddr(tuner)
        val out = IntArray(256) { -1 }
        for (r in 0..255) {
            out[r] = try { lgReadReg(addr, r) } catch (_: Exception) { -1 }
        }
        out
    }

    fun readTunerFwRev(tuner: Int): String = withTunerGate(tuner) { addr ->
        val rev = siCmd(addr, byteArrayOf(0x11), readLen = 10, timeoutMs = 300)
        "${rev[2].toInt().toChar()}.${rev[3].toInt().toChar()}.${rev[4].toInt() and 0xFF} (part=${rev[1].toInt() and 0xFF})"
    }

    fun resetDemodGpio(tuner: Int) = synchronized(ioLock) {
        val mask = if (tuner == 0) 0x40 else 0x20
        val cur = readReg(0x80)
        writeReg(0x80, cur and mask.inv())
        Thread.sleep(100)
        writeReg(0x80, cur or mask)
        Thread.sleep(100)
    }

    fun softResetDemod(tuner: Int) = synchronized(ioLock) {
        selectI2cBus1()
        val addr = demodAddr(tuner)
        lgSetBit(addr, 0x0000, 7, false)
        Thread.sleep(25)
        lgSetBit(addr, 0x0000, 7, true)
        Thread.sleep(25)
    }

    private fun tuneSi2157(tuner: Int, freqHz: Long): Pair<Int, Long> {
        val hz = freqHz.coerceIn(42_000_000L, 870_000_000L)
        return withTunerGate(tuner) { addr ->
            siCmd(addr, byteArrayOf(0x14, 0x00, 0x03, 0x07, 0x06, 0x01), readLen = 4, timeoutMs = 300)
            siCmd(addr, byteArrayOf(0x14, 0x00, 0x06, 0x07, 0xB2.toByte(), 0x0C), readLen = 4, timeoutMs = 300)
            siCmd(
                addr,
                byteArrayOf(
                    0x41, 0x00, 0x00, 0x00,
                    (hz and 0xFF).toByte(),
                    ((hz ushr 8) and 0xFF).toByte(),
                    ((hz ushr 16) and 0xFF).toByte(),
                    ((hz ushr 24) and 0xFF).toByte()
                ),
                readLen = 1,
                timeoutMs = 500
            )
            Thread.sleep(30)
            val st = siCmd(addr, byteArrayOf(0x42, 0x00), readLen = 12, timeoutMs = 300)
            val rawRssi = st[3].toInt() and 0xFF
            val rssiDbm = if (rawRssi > 127) rawRssi - 256 else rawRssi
            val actualHz = ((st[4].toLong() and 0xFF) or
                ((st[5].toLong() and 0xFF) shl 8) or
                ((st[6].toLong() and 0xFF) shl 16) or
                ((st[7].toLong() and 0xFF) shl 24))
            rssiDbm to actualHz
        }
    }

    fun probeRssi(tuner: Int, freqHz: Long): Int = tuneSi2157(tuner, freqHz).first

    fun tuneAtsc(
        tuner: Int,
        freqHz: Long,
        fastScan: Boolean = false,
        mpeg70Override: Int = -1,
        mpeg71Override: Int = -1
    ): TuneReport {
        val (rssi, tunedHz) = tuneSi2157(tuner, freqHz)
        val polls = if (fastScan) 4 else 6
        var specInv = true
        configureLgdt3306a(tuner, true, mpeg70Override, mpeg71Override)
        var status = readDemodStatus(tuner)
        repeat(polls) {
            if (!status.locked) {
                Thread.sleep(if (fastScan) 160 else 200)
                status = readDemodStatus(tuner)
            }
        }
        if (!status.locked) {
            specInv = false
            configureLgdt3306a(tuner, false, mpeg70Override, mpeg71Override)
            repeat(polls) {
                if (!status.locked) {
                    Thread.sleep(if (fastScan) 160 else 200)
                    status = readDemodStatus(tuner)
                }
            }
        }
        try { setLed(tuner, status.locked) } catch (_: Exception) {}
        return TuneReport(tunedHz, rssi, status, specInv)
    }

    fun close() = synchronized(ioLock) {
        claimedIfaces.forEach {
            try { conn.releaseInterface(it) } catch (_: Exception) {}
        }
        claimedIfaces.clear()
        try { conn.close() } catch (_: Exception) {}
    }
}
