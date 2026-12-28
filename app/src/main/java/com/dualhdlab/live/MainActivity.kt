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
import android.provider.Settings
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import kotlin.concurrent.thread

/**
 * Holds active USB + live server state across Activity recreations or VLC fullscreen switching.
 */
object StreamHolder {
    var activeConn: UsbDeviceConnection? = null
    var tuner: DualHdTuner? = null
    var selectedTuner: Int = 0
    var fwBytes: ByteArray? = null
    var fwReady: Boolean = false
    var activeStationMajor: Int? = null
    var activeLabel: String = ""
    var activeLocked: Boolean = false
    var isTuning: Boolean = false
    var lastStatusLine: String = "Connect WinTV-dualHD (2040:826D) to start."
    var lastRfLine: String = "RSSI: — | Lock: — | SNR: —"
    var lastStatsLine: String = "Stream: idle"
    @Volatile var onStatusListener: ((String) -> Unit)? = null
    @Volatile var onStatsListener: ((String) -> Unit)? = null
    val liveServer = LiveTsServer(8080)
}

class MainActivity : Activity() {
    companion object {
        private const val ACTION_USB_PERMISSION = "com.dualhdlab.live.USB_PERMISSION"
        private const val REQ_PICK_FW = 1001
        private const val FW_CACHE_NAME = "dvb-tuner-si2157-a30-01.fw"
    }

    private lateinit var usbManager: UsbManager
    private lateinit var statusView: TextView
    private lateinit var nowPlayingView: TextView
    private lateinit var rfView: TextView
    private lateinit var statsView: TextView
    private lateinit var fwView: TextView
    private lateinit var tunerBtn: Button
    private lateinit var bufBtn: Button
    private lateinit var openVlcBtn: Button
    private lateinit var virtualInput: EditText
    private val stationButtons = HashMap<Int, Button>()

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
                stopAllStreaming()
                StreamHolder.tuner?.close()
                StreamHolder.tuner = null
                StreamHolder.activeConn = null
                StreamHolder.fwReady = false
                StreamHolder.activeStationMajor = null
                StreamHolder.activeLabel = ""
                StreamHolder.activeLocked = false
                updateSelectionUi()
                setStatus("USB device disconnected.")
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        usbManager = getSystemService(Context.USB_SERVICE) as UsbManager

        // Restore cached firmware if user already picked it once
        if (StreamHolder.fwBytes == null) {
            val cached = File(filesDir, FW_CACHE_NAME)
            if (cached.exists() && cached.length() % 17L == 0L) {
                StreamHolder.fwBytes = cached.readBytes()
            }
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#090C11"))
            setPadding(36, 48, 36, 48)
        }

        val title = TextView(this).apply {
            text = "DualHD Live v1.2 (arm64)"
            textSize = 22f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#F1F5F9"))
        }
        statusView = makeMonoText(
            if (StreamHolder.tuner != null) "Connected · Tuner ${StreamHolder.selectedTuner} active"
            else "Connect WinTV-dualHD (2040:826D) to start."
        )
        fwView = makeMonoText(
            StreamHolder.fwBytes?.let { "Cached FW: ${it.size} bytes ready" }
                ?: "Firmware not loaded yet (dvb-tuner-si2157-a30-01.fw)"
        )
        rfView = makeMonoText(StreamHolder.lastRfLine)
        statsView = makeMonoText(StreamHolder.lastStatsLine).apply {
            setTextColor(Color.parseColor("#38BDF8"))
        }

        root.addView(title)
        root.addView(space(10))
        root.addView(statusView)
        root.addView(space(6))
        root.addView(fwView)
        root.addView(space(6))
        root.addView(rfView)
        root.addView(space(4))
        root.addView(statsView)
        root.addView(space(20))

        val row1 = row()
        row1.addView(makeButton("Connect USB", "#F59E0B", "#090C11") { connectUsb() }, weight1())
        row1.addView(makeButton("Load .fw", "#17202C", "#F1F5F9") { pickFirmware() }, weight1())
        root.addView(row1)
        root.addView(space(10))

        val row2 = row()
        row2.addView(makeButton("Flash Si2157", "#17202C", "#F1F5F9") { flashFirmware() }, weight1())
        tunerBtn = makeButton("Active: Tuner ${StreamHolder.selectedTuner}", "#17202C", "#F1F5F9") {
            stopAllStreaming()
            StreamHolder.selectedTuner = if (StreamHolder.selectedTuner == 0) 1 else 0
            StreamHolder.fwReady = false
            StreamHolder.activeStationMajor = null
            StreamHolder.activeLabel = ""
            StreamHolder.activeLocked = false
            updateSelectionUi()
            setStatus("Switched to Tuner ${StreamHolder.selectedTuner} (will flash FW on tune).")
        }
        row2.addView(tunerBtn, weight1())
        root.addView(row2)
        root.addView(space(20))

        nowPlayingView = TextView(this).apply {
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(24, 18, 24, 18)
            setBackgroundColor(Color.parseColor("#10151D"))
            setTextColor(Color.parseColor("#CBD5E1"))
        }
        root.addView(nowPlayingView)
        root.addView(space(14))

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
            if (st != null) tuneAndStream(st)
            else setStatus("Try 6, 7, 8, 10, 15, 43, 54 or callsign.")
        }, weight1())
        root.addView(searchRow)
        root.addView(space(12))

        KnoxvilleStations.ALL.chunked(2).forEach { pair ->
            val r = row()
            pair.forEach { st ->
                val btn = makeButton(
                    "${st.virtualMajor} ${st.callsign} (${st.network})\nRF ${st.rfChannel} · ${st.centerMHz} MHz",
                    "#10151D",
                    "#E2E8F0"
                ) {
                    tuneAndStream(st)
                }
                stationButtons[st.virtualMajor] = btn
                r.addView(btn, weight1())
            }
            if (pair.size == 1) r.addView(LinearLayout(this), weight1())
            root.addView(r)
            root.addView(space(8))
        }

        root.addView(space(18))
        openVlcBtn = makeButton("Open Live in VLC", "#10B981", "#090C11") {
            val titleLabel = if (StreamHolder.activeLabel.isNotEmpty()) StreamHolder.activeLabel else "DualHD Live ATSC"
            StreamHolder.liveServer.openInVlc(this, titleLabel)
        }
        root.addView(openVlcBtn)
        root.addView(space(8))
        val utilRow = row()
        utilRow.addView(makeButton("Copy URL", "#17202C", "#F1F5F9") {
            val cb = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cb.setPrimaryClip(ClipData.newPlainText("ATSC URL", StreamHolder.liveServer.streamUrl))
            setStatus("Copied ${StreamHolder.liveServer.streamUrl}")
        }, weight1())
        bufBtn = makeButton("Buf: ${StreamHolder.liveServer.leadInSeconds}s", "#17202C", "#38BDF8") {
            val next = when (StreamHolder.liveServer.leadInSeconds) {
                5 -> 3
                3 -> 1
                else -> 5
            }
            StreamHolder.liveServer.leadInSeconds = next
            bufBtn.text = "Buf: ${next}s"
            setStatus("Read-ahead set to ${next}s (applies next time VLC connects).")
        }
        utilRow.addView(bufBtn, weight1())
        utilRow.addView(makeButton("Battery", "#17202C", "#FDE68A") {
            try {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            } catch (_: Exception) {
                setStatus("Open Settings → Apps → DualHD Live → Battery → Unrestricted.")
            }
        }, weight1())
        root.addView(utilRow)
        root.addView(space(8))
        root.addView(makeButton("Stop Stream", "#7F1D1D", "#FEE2E2") {
            stopAllStreaming()
            StreamHolder.activeLocked = false
            updateSelectionUi()
            setStatus("Stream stopped.")
        })

        // Apply system bar / cutout insets so Android 15 edge-to-edge (Moto G Stylus 2025) never overlaps UI
        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#090C11"))
            addView(root)
            setOnApplyWindowInsetsListener { v, insets ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val bars = insets.getInsets(
                        WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
                    )
                    v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                } else {
                    @Suppress("DEPRECATION")
                    v.setPadding(
                        insets.systemWindowInsetLeft,
                        insets.systemWindowInsetTop,
                        insets.systemWindowInsetRight,
                        insets.systemWindowInsetBottom
                    )
                }
                insets
            }
        }
        setContentView(scroll)
        updateSelectionUi()

        val filter = IntentFilter().apply {
            addAction(ACTION_USB_PERMISSION)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(usbReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(usbReceiver, filter)
        }

        // Auto-open if launched via USB_DEVICE_ATTACHED and permission is already granted
        if (intent?.action == UsbManager.ACTION_USB_DEVICE_ATTACHED && StreamHolder.tuner == null) {
            val dev = usbManager.deviceList.values.firstOrNull {
                it.vendorId == 0x2040 && (it.productId == 0x826D || it.productId == 0x026D)
            }
            if (dev != null && usbManager.hasPermission(dev)) {
                openDevice(dev)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        StreamHolder.onStatusListener = { msg -> runOnUiThread { statusView.text = msg } }
        StreamHolder.onStatsListener = { line -> runOnUiThread { statsView.text = line } }
        statusView.text = StreamHolder.lastStatusLine
        rfView.text = StreamHolder.lastRfLine
        statsView.text = StreamHolder.lastStatsLine
        updateSelectionUi()
    }

    override fun onPause() {
        super.onPause()
        StreamHolder.onStatusListener = null
        StreamHolder.onStatsListener = null
    }

    override fun onDestroy() {
        super.onDestroy()
        try { unregisterReceiver(usbReceiver) } catch (_: Exception) {}
        // Keep StreamHolder + LiveStreamService running if actively streaming so VLC isn't interrupted!
    }

    private fun stopAllStreaming() {
        StreamHolder.liveServer.stop()
        LiveStreamService.stop(this)
        StreamHolder.lastStatsLine = "Stream: idle"
        StreamHolder.onStatsListener?.invoke(StreamHolder.lastStatsLine)
    }

    private fun updateSelectionUi() = runOnUiThread {
        tunerBtn.text = "Active: Tuner ${StreamHolder.selectedTuner}"
        val activeMajor = StreamHolder.activeStationMajor
        KnoxvilleStations.ALL.forEach { st ->
            val btn = stationButtons[st.virtualMajor] ?: return@forEach
            val isSelected = st.virtualMajor == activeMajor
            when {
                isSelected && StreamHolder.isTuning -> {
                    btn.text = "TUNING ${st.virtualMajor} ${st.callsign}…\nRF ${st.rfChannel} · ${st.centerMHz} MHz"
                    btn.setBackgroundColor(Color.parseColor("#F59E0B"))
                    btn.setTextColor(Color.parseColor("#090C11"))
                }
                isSelected && StreamHolder.activeLocked -> {
                    btn.text = "● ${st.virtualMajor} ${st.callsign} (LIVE)\nRF ${st.rfChannel} · ${st.centerMHz} MHz"
                    btn.setBackgroundColor(Color.parseColor("#10B981"))
                    btn.setTextColor(Color.parseColor("#090C11"))
                }
                isSelected -> {
                    btn.text = "● ${st.virtualMajor} ${st.callsign} (NO LOCK)\nRF ${st.rfChannel} · ${st.centerMHz} MHz"
                    btn.setBackgroundColor(Color.parseColor("#991B1B"))
                    btn.setTextColor(Color.parseColor("#FEE2E2"))
                }
                else -> {
                    btn.text = "${st.virtualMajor} ${st.callsign} (${st.network})\nRF ${st.rfChannel} · ${st.centerMHz} MHz"
                    btn.setBackgroundColor(Color.parseColor("#10151D"))
                    btn.setTextColor(Color.parseColor("#E2E8F0"))
                }
            }
        }

        if (activeMajor == null) {
            nowPlayingView.text = "Selected: None — tap any Knoxville station below"
            nowPlayingView.setBackgroundColor(Color.parseColor("#10151D"))
            nowPlayingView.setTextColor(Color.parseColor("#94A3B8"))
            openVlcBtn.text = "Open Live in VLC"
        } else if (StreamHolder.isTuning) {
            nowPlayingView.text = "Tuning ${StreamHolder.activeLabel}…"
            nowPlayingView.setBackgroundColor(Color.parseColor("#451A03"))
            nowPlayingView.setTextColor(Color.parseColor("#FDE68A"))
            openVlcBtn.text = "Open Live in VLC"
        } else if (StreamHolder.activeLocked) {
            nowPlayingView.text = "READY · ${StreamHolder.activeLabel} (LOCKED)"
            nowPlayingView.setBackgroundColor(Color.parseColor("#064E3B"))
            nowPlayingView.setTextColor(Color.parseColor("#A7F3D0"))
            openVlcBtn.text = "▶ Open Ch $activeMajor in VLC"
        } else {
            nowPlayingView.text = "SELECTED · ${StreamHolder.activeLabel} (No Lock)"
            nowPlayingView.setBackgroundColor(Color.parseColor("#450A0A"))
            nowPlayingView.setTextColor(Color.parseColor("#FECACA"))
            openVlcBtn.text = "Open Ch $activeMajor in VLC"
        }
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
        StreamHolder.activeConn = conn
        val t = DualHdTuner(dev, conn)
        StreamHolder.tuner = t
        thread {
            try {
                t.initBridge()
                val chip = t.readReg(0x0A)
                setStatus("Connected · EM28xx 0x${chip.toString(16).uppercase()} · Tuner ${StreamHolder.selectedTuner} ready.")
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
            StreamHolder.fwBytes = bytes
            File(filesDir, FW_CACHE_NAME).writeBytes(bytes)
            fwView.text = "Firmware saved: ${bytes.size} bytes ready."
        }
    }

    private fun flashFirmware() {
        val t = StreamHolder.tuner ?: run { setStatus("Connect USB first."); return }
        val fw = StreamHolder.fwBytes ?: run { setStatus("Load dvb-tuner-si2157-a30-01.fw first."); return }
        setStatus("Flashing Si2157 on Tuner ${StreamHolder.selectedTuner}…")
        thread {
            try {
                val rev = t.flashSi2157Firmware(StreamHolder.selectedTuner, fw) { done, total ->
                    setStatus("Uploading FW $done/$total…")
                }
                StreamHolder.fwReady = true
                setStatus("Si2157 ready · FW $rev (Tuner ${StreamHolder.selectedTuner})")
            } catch (e: Exception) {
                setStatus("Flash error: ${e.message}")
            }
        }
    }

    private fun tuneAndStream(st: KnoxvilleStation) {
        val t = StreamHolder.tuner ?: run { setStatus("Connect USB first."); return }
        val conn = StreamHolder.activeConn ?: return
        val label = "${st.virtualMajor} ${st.callsign} (${st.network}) · RF ${st.rfChannel}"
        StreamHolder.activeStationMajor = st.virtualMajor
        StreamHolder.activeLabel = label
        StreamHolder.activeLocked = false
        StreamHolder.isTuning = true
        updateSelectionUi()

        val fw = StreamHolder.fwBytes
        val tunerIdx = StreamHolder.selectedTuner
        thread {
            try {
                // Stop previous USB reader cleanly before sending I2C tune commands
                StreamHolder.liveServer.stop()

                if (!StreamHolder.fwReady && fw != null) {
                    setStatus("Auto-flashing Si2157 first…")
                    t.flashSi2157Firmware(tunerIdx, fw) { d, tot ->
                        setStatus("Auto-flashing FW $d/$tot…")
                    }
                    StreamHolder.fwReady = true
                }

                setStatus("Tuning $label…")
                val report = t.tuneAtsc(tunerIdx, st.centerHz)
                val locked = report.demod.locked
                val lockTxt = if (locked) "LOCKED" else "No Lock"
                StreamHolder.activeLocked = locked
                StreamHolder.isTuning = false
                StreamHolder.lastRfLine = "RSSI: ${report.rssiDbm} dBm | $lockTxt | SNR: %.1f dB | r80=0x%02X".format(
                    report.demod.snrDb, report.demod.reg80
                )
                runOnUiThread { rfView.text = StreamHolder.lastRfLine }
                updateSelectionUi()

                val pair = t.findBulkInEndpoint(tunerIdx)
                if (pair == null) {
                    setStatus("Bulk IN endpoint not found for Tuner $tunerIdx.")
                    return@thread
                }
                t.ensureClaimed(pair.first)

                // Start Foreground Service so Android never throttles USB while VLC is fullscreen
                LiveStreamService.start(applicationContext, label)

                StreamHolder.liveServer.start(
                    tuner = t,
                    tunerIndex = tunerIdx,
                    epIn = pair.second,
                    conn = conn,
                    onStatus = { msg -> setStatus(msg) },
                    onStats = { s ->
                        val syncStr = if (s.syncLocked) "SYNC OK" else "NO SYNC"
                        val vlcStr = if (s.clientConnected) "VLC ON" else "idle"
                        val line = "%.2f MB/s · %s · resync %d · drop %dB · %s (%s)".format(
                            s.mbPerSec, syncStr, s.resyncCount, s.droppedBytes, vlcStr, s.readerMode
                        )
                        StreamHolder.lastStatsLine = line
                        StreamHolder.onStatsListener?.invoke(line)
                    }
                )
                setStatus("$label · $lockTxt — tap Open Live in VLC!")
            } catch (e: Exception) {
                StreamHolder.isTuning = false
                StreamHolder.activeLocked = false
                updateSelectionUi()
                setStatus("Tune error: ${e.message}")
            }
        }
    }

    private fun setStatus(msg: String) {
        StreamHolder.lastStatusLine = msg
        StreamHolder.onStatusListener?.invoke(msg)
    }

    private fun makeMonoText(text: String) = TextView(this).apply {
        this.text = text
        textSize = 11.5f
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
