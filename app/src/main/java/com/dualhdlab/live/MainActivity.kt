package com.dualhdlab.live

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.Typeface
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import kotlin.concurrent.thread

class MainActivity : Activity() {
    companion object {
        private const val ACTION_USB_PERMISSION = "com.dualhdlab.live.USB_PERMISSION"
        private const val REQ_PICK_FW = 1001
        private const val FW_CACHE_NAME = "dvb-tuner-si2157-a30-01.fw"
    }

    private lateinit var usbManager: UsbManager
    private lateinit var statusView: TextView
    private lateinit var rfView: TextView
    private lateinit var fwView: TextView
    private lateinit var virtualInput: EditText

    private var activeConn: UsbDeviceConnection? = null
    private var tuner: DualHdTuner? = null
    private var selectedTuner = 0
    private var fwBytes: ByteArray? = null
    private var fwReady = false
    private val liveServer = LiveTsServer(8080)

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == ACTION_USB_PERMISSION) {
                val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                val device = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
                }
                if (granted && device != null) openDevice(device)
                else setStatus("USB permission denied.")
            } else if (intent?.action == UsbManager.ACTION_USB_DEVICE_DETACHED) {
                liveServer.stop()
                tuner?.close()
                tuner = null
                activeConn = null
                fwReady = false
                setStatus("USB device disconnected.")
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        usbManager = getSystemService(Context.USB_SERVICE) as UsbManager

        // Restore cached firmware if user already picked it once
        val cached = File(filesDir, FW_CACHE_NAME)
        if (cached.exists() && cached.length() % 17L == 0L) {
            fwBytes = cached.readBytes()
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#090C11"))
            setPadding(36, 48, 36, 48)
        }

        val title = TextView(this).apply {
            text = "DualHD Live (ATSC 1.0)"
            textSize = 22f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#F1F5F9"))
        }
        statusView = makeMonoText("Connect WinTV-dualHD (2040:826D) to start.")
        fwView = makeMonoText(
            fwBytes?.let { "Cached FW: ${it.size} bytes ready" }
                ?: "Firmware not loaded yet (dvb-tuner-si2157-a30-01.fw)"
        )
        rfView = makeMonoText("RSSI: — | Lock: — | SNR: —")

        root.addView(title)
        root.addView(space(12))
        root.addView(statusView)
        root.addView(space(8))
        root.addView(fwView)
        root.addView(space(8))
        root.addView(rfView)
        root.addView(space(24))

        val row1 = row()
        row1.addView(makeButton("Connect USB", "#F59E0B", "#090C11") { connectUsb() }, weight1())
        row1.addView(makeButton("Load .fw", "#17202C", "#F1F5F9") { pickFirmware() }, weight1())
        root.addView(row1)
        root.addView(space(12))

        val row2 = row()
        row2.addView(makeButton("Flash Si2157", "#17202C", "#F1F5F9") { flashFirmware() }, weight1())
        row2.addView(makeButton("Tuner 0 / 1", "#17202C", "#F1F5F9") {
            selectedTuner = if (selectedTuner == 0) 1 else 0
            fwReady = false
            setStatus("Switched to Tuner $selectedTuner (flash FW before tuning).")
        }, weight1())
        root.addView(row2)
        root.addView(space(24))

        val label = TextView(this).apply {
            text = "Knoxville, TN OTA Stations"
            textSize = 14f
            setTextColor(Color.parseColor("#CBD5E1"))
        }
        root.addView(label)
        root.addView(space(10))

        virtualInput = EditText(this).apply {
            hint = "Virtual ch (8, 10, WBIR…)"
            setHintTextColor(Color.parseColor("#64748B"))
            setTextColor(Color.parseColor("#F1F5F9"))
            setBackgroundColor(Color.parseColor("#10151D"))
            setPadding(24, 18, 24, 18)
        }
        val searchRow = row()
        searchRow.addView(virtualInput, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 2f))
        searchRow.addView(makeButton("Tune", "#F59E0B", "#090C11") {
            val st = KnoxvilleStations.lookup(virtualInput.text.toString())
            if (st != null) tuneAndStream(st.centerHz, "${st.virtualMajor} ${st.callsign} (${st.network}) · RF ${st.rfChannel}")
            else setStatus("Try 6, 7, 8, 10, 15, 43, 54 or callsign.")
        }, weight1())
        root.addView(searchRow)
        root.addView(space(12))

        KnoxvilleStations.ALL.chunked(2).forEach { pair ->
            val r = row()
            pair.forEach { st ->
                r.addView(
                    makeButton("${st.virtualMajor} ${st.callsign} (${st.network})\nRF ${st.rfChannel} · ${st.centerMHz} MHz", "#10151D", "#E2E8F0") {
                        tuneAndStream(st.centerHz, "${st.virtualMajor} ${st.callsign} (${st.network})")
                    },
                    weight1()
                )
            }
            if (pair.size == 1) r.addView(LinearLayout(this), weight1())
            root.addView(r)
            root.addView(space(8))
        }

        root.addView(space(20))
        val playRow = row()
        playRow.addView(makeButton("Open Live in VLC", "#10B981", "#090C11") {
            liveServer.openInVlc(this)
        }, weight1())
        playRow.addView(makeButton("Copy URL", "#17202C", "#F1F5F9") {
            val cb = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cb.setPrimaryClip(ClipData.newPlainText("ATSC URL", liveServer.streamUrl))
            setStatus("Copied ${liveServer.streamUrl}")
        }, weight1())
        root.addView(playRow)
        root.addView(space(8))
        root.addView(makeButton("Stop Stream", "#7F1D1D", "#FEE2E2") {
            liveServer.stop()
            try { tuner?.setTsCapture(selectedTuner, false) } catch (_: Exception) {}
            setStatus("Stream stopped.")
        })

        val scroll = ScrollView(this).apply { addView(root) }
        setContentView(scroll)

        val filter = IntentFilter().apply {
            addAction(ACTION_USB_PERMISSION)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(usbReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(usbReceiver, filter)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        liveServer.stop()
        try { unregisterReceiver(usbReceiver) } catch (_: Exception) {}
        tuner?.close()
    }

    private fun connectUsb() {
        val dev = usbManager.deviceList.values.firstOrNull {
            it.vendorId == 0x2040 && (it.productId == 0x826D || it.productId == 0x026D)
        }
        if (dev == null) {
            setStatus("WinTV-dualHD (2040:826D) not found. Check OTG cable.")
            return
        }
        if (usbManager.hasPermission(dev)) {
            openDevice(dev)
        } else {
            val pi = PendingIntent.getBroadcast(
                this,
                0,
                Intent(ACTION_USB_PERMISSION).setPackage(packageName),
                PendingIntent.FLAG_MUTABLE
            )
            usbManager.requestPermission(dev, pi)
            setStatus("Approve the USB popup…")
        }
    }

    private fun openDevice(dev: UsbDevice) {
        val conn = usbManager.openDevice(dev) ?: run {
            setStatus("Failed to open USB device.")
            return
        }
        activeConn = conn
        val t = DualHdTuner(dev, conn)
        tuner = t
        thread {
            try {
                t.initBridge()
                val chip = t.readReg(0x0A)
                setStatus("Connected · EM28xx chip 0x${chip.toString(16).uppercase()} · Tuner $selectedTuner ready.")
            } catch (e: Exception) {
                setStatus("Init error: ${e.message}")
            }
        }
    }

    private fun pickFirmware() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        startActivityForResult(intent, REQ_PICK_FW)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_PICK_FW && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return
            if (bytes.size % 17 != 0) {
                fwView.text = "Invalid file (${bytes.size}B). Pick dvb-tuner-si2157-a30-01.fw"
                return
            }
            fwBytes = bytes
            File(filesDir, FW_CACHE_NAME).writeBytes(bytes)
            fwView.text = "Firmware saved: ${bytes.size} bytes ready."
        }
    }

    private fun flashFirmware() {
        val t = tuner ?: run { setStatus("Connect USB first."); return }
        val fw = fwBytes ?: run { setStatus("Load dvb-tuner-si2157-a30-01.fw first."); return }
        setStatus("Flashing Si2157 on Tuner $selectedTuner…")
        thread {
            try {
                val rev = t.flashSi2157Firmware(selectedTuner, fw) { done, total ->
                    setStatus("Uploading FW $done/$total…")
                }
                fwReady = true
                setStatus("Si2157 ready · FW $rev (Tuner $selectedTuner)")
            } catch (e: Exception) {
                setStatus("Flash error: ${e.message}")
            }
        }
    }

    private fun tuneAndStream(freqHz: Long, label: String) {
        val t = tuner ?: run { setStatus("Connect USB first."); return }
        val conn = activeConn ?: return
        val fw = fwBytes
        if (!fwReady && fw != null) {
            setStatus("Auto-flashing Si2157 first…")
        }
        thread {
            try {
                if (!fwReady && fw != null) {
                    t.flashSi2157Firmware(selectedTuner, fw) { d, tot ->
                        setStatus("Auto-flashing FW $d/$tot…")
                    }
                    fwReady = true
                }
                setStatus("Tuning $label…")
                val report = t.tuneAtsc(selectedTuner, freqHz)
                val lockTxt = if (report.demod.locked) "LOCKED" else "No Lock"
                runOnUiThread {
                    rfView.text = "RSSI: ${report.rssiDbm} dBm | $lockTxt | SNR: %.1f dB".format(report.demod.snrDb)
                }
                val pair = t.findBulkInEndpoint(selectedTuner)
                if (pair == null) {
                    setStatus("Bulk IN endpoint not found for Tuner $selectedTuner.")
                    return@thread
                }
                t.ensureClaimed(pair.first)
                liveServer.start(t, selectedTuner, pair.second, conn) { msg -> setStatus(msg) }
                setStatus("$label · $lockTxt — tap Open Live in VLC!")
            } catch (e: Exception) {
                setStatus("Tune error: ${e.message}")
            }
        }
    }

    private fun setStatus(msg: String) = runOnUiThread { statusView.text = msg }

    private fun makeMonoText(text: String) = TextView(this).apply {
        this.text = text
        textSize = 12f
        typeface = Typeface.MONOSPACE
        setTextColor(Color.parseColor("#94A3B8"))
    }

    private fun makeButton(label: String, bg: String, fg: String, onClick: () -> Unit) =
        Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 12f
            setTextColor(Color.parseColor(fg))
            setBackgroundColor(Color.parseColor(bg))
            setPadding(16, 20, 16, 20)
            setOnClickListener { onClick() }
        }

    private fun row() = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    private fun weight1() = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
        setMargins(6, 0, 6, 0)
    }

    private fun space(dp: Int) = TextView(this).apply { height = dp }
}
