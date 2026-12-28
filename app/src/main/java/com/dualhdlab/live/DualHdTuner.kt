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
    private var claimedIface: UsbInterface? = null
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

    fun ensureClaimed(iface: UsbInterface): Boolean {
        if (claimedIface == iface) return true
        claimedIface?.let { conn.releaseInterface(it) }
        val ok = conn.claimInterface(iface, true)
        if (ok) claimedIface = iface
        return ok
    }

    fun readReg(reg: Int): Int {
        val n = conn.controlTransfer(0xC0, 0x00, 0x0000, reg and 0xFFFF, oneByte, 1, 500)
        if (n < 1) throw IllegalStateException("EM28174 readReg 0x${reg.toString(16)} failed ($n)")
        return oneByte[0].toInt() and 0xFF
    }

    fun writeReg(reg: Int, value: Int) {
        oneByte[0] = (value and 0xFF).toByte()
        val n = conn.controlTransfer(0x40, 0x00, 0x0000, reg and 0xFFFF, oneByte, 1, 500)
        if (n < 0) throw IllegalStateException("EM28174 writeReg 0x${reg.toString(16)} failed ($n)")
    }

    private fun writeRegBits(reg: Int, value: Int, mask: Int): Int {
        val cur = readReg(reg)
        val next = (cur and mask.inv()) or (value and mask)
        writeReg(reg, next)
        return next
    }

    private fun selectI2cBus1() {
        // Bus 1 @ 400 kHz: verified R06 = 0x45 on WinTV-dualHD 01595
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

    private fun <T> withTunerGate(tuner: Int, block: (Int) -> T): T {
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

    fun initBridge() {
        // Exact verified hauppauge_dualhd_dvb GPIO reset sequence (em28xx-cards.c)
        writeReg(0x80, 0xBF) // Demod 0 reset low (GPIO_6)
        Thread.sleep(100)
        writeReg(0x80, 0xFF) // Release reset
        Thread.sleep(100)
        writeReg(0x80, 0xDF) // Demod 1 reset low (GPIO_5)
        Thread.sleep(100)
        writeReg(0x80, 0xFF) // Release reset
        Thread.sleep(100)
        writeReg(0x5F, 0x00) // Reset TS filters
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

    private fun configureLgdt3306a(tuner: Int, specInv: Boolean) {
        selectI2cBus1()
        val addr = demodAddr(tuner)

        // Analog/ADC/PLL init (0x0005=0xA5, 0x0006=0x64 for 25 MHz XTAL)
        lgSetBit(addr, 0x0003, 6, false)
        val cur04 = lgReadReg(addr, 0x0004)
        lgWriteReg(addr, 0x0004, (cur04 or 0x80) and 0x0C.inv())
        lgSetBit(addr, 0x0005, 6, false)
        val cur05 = lgReadReg(addr, 0x0005)
        lgWriteReg(addr, 0x0005, (cur05 and 0xC0) or 0x25)
        lgWriteReg(addr, 0x0006, 0x64)

        // Serial MPEG-TS + rising clock edge + active-high valid (verified verbatim)
        lgSetBit(addr, 0x0071, 7, false)
        lgSetBit(addr, 0x0071, 6, false)
        val cur70 = lgReadReg(addr, 0x0070)
        lgWriteReg(addr, 0x0070, cur70 or 0x10 or 0x04 or 0x02)

        // ATSC 1.0 (8-VSB), 6 MHz, 3.25 MHz IF
        lgWriteReg(addr, 0x0008, 0x80)
        val cur02 = lgReadReg(addr, 0x0002) and 0x0C.inv()
        lgWriteReg(addr, 0x0002, if (specInv) (cur02 or 0x04) else cur02)
        val cur09 = lgReadReg(addr, 0x0009)
        lgWriteReg(addr, 0x0009, (cur09 and 0xE3) or 0x0C)
        lgWriteReg(addr, 0x0010, 0x34)
        lgWriteReg(addr, 0x0011, 0x00)

        // Soft reset
        lgSetBit(addr, 0x0000, 7, false)
        Thread.sleep(20)
        lgSetBit(addr, 0x0000, 7, true)
        Thread.sleep(20)
    }

    fun readDemodStatus(tuner: Int): DemodStatus {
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

    fun setLed(tuner: Int, on: Boolean) {
        val mask = if (tuner == 0) 0x02 else 0x08
        writeRegBits(0x80, if (on) 0x00 else mask, mask)
    }

    fun setTsCapture(tuner: Int, enable: Boolean) {
        val pktReg = if (tuner == 0) 0x5D else 0x5E
        val capMask = if (tuner == 0) 0x01 else 0x10
        val filterMask = if (tuner == 0) 0x02 else 0x20
        if (enable) writeReg(pktReg, 0x40)
        writeRegBits(0x5F, if (enable) capMask else 0x00, capMask or filterMask)
    }

    fun tuneAtsc(tuner: Int, freqHz: Long): TuneReport {
        val hz = freqHz.coerceIn(42_000_000L, 870_000_000L)
        val (rssi, tunedHz) = withTunerGate(tuner) { addr ->
            // DTV_MODE (0x0703): 6 MHz ATSC, inversion=1
            siCmd(addr, byteArrayOf(0x14, 0x00, 0x03, 0x07, 0x06, 0x01), readLen = 4, timeoutMs = 300)
            // DTV_LIF_FREQ (0x0706): 3250 kHz (0x0CB2)
            siCmd(addr, byteArrayOf(0x14, 0x00, 0x06, 0x07, 0xB2.toByte(), 0x0C), readLen = 4, timeoutMs = 300)
            // TUNER_TUNE_FREQ (0x41)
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

        var specInv = true
        configureLgdt3306a(tuner, true)
        var status = readDemodStatus(tuner)
        repeat(6) {
            if (!status.locked) {
                Thread.sleep(200)
                status = readDemodStatus(tuner)
            }
        }
        if (!status.locked) {
            specInv = false
            configureLgdt3306a(tuner, false)
            repeat(6) {
                if (!status.locked) {
                    Thread.sleep(200)
                    status = readDemodStatus(tuner)
                }
            }
        }
        try { setLed(tuner, status.locked) } catch (_: Exception) {}
        return TuneReport(tunedHz, rssi, status, specInv)
    }

    fun close() {
        claimedIface?.let { conn.releaseInterface(it) }
        claimedIface = null
        conn.close()
    }
}
