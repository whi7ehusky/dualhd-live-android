package com.dualhdlab.live

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.hardware.usb.UsbRequest
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

data class AppTheme(
    val id: String,
    val label: String,
    val bg: String,
    val card: String,
    val cardAlt: String,
    val border: String,
    val text: String,
    val muted: String,
    val accent: String,
    val onAccent: String,
    val ok: String,
    val okBg: String,
    val okText: String,
    val err: String,
    val errBg: String,
    val errText: String
)

object AppThemes {
    val ALL = listOf(
        AppTheme(
            id = "obsidian", label = "Obsidian Lab",
            bg = "#090C11", card = "#10151D", cardAlt = "#17202C", border = "#1D2633",
            text = "#F1F5F9", muted = "#94A3B8", accent = "#F59E0B", onAccent = "#090C11",
            ok = "#10B981", okBg = "#064E3B", okText = "#A7F3D0",
            err = "#991B1B", errBg = "#450A0A", errText = "#FECACA"
        ),
        AppTheme(
            id = "amoled", label = "AMOLED Black",
            bg = "#000000", card = "#0A0A0A", cardAlt = "#141414", border = "#262626",
            text = "#FFFFFF", muted = "#A3A3A3", accent = "#22D3EE", onAccent = "#000000",
            ok = "#10B981", okBg = "#022C22", okText = "#6EE7B7",
            err = "#DC2626", errBg = "#2A0404", errText = "#FCA5A5"
        ),
        AppTheme(
            id = "slate", label = "Midnight Slate",
            bg = "#0F172A", card = "#1E293B", cardAlt = "#334155", border = "#334155",
            text = "#F8FAFC", muted = "#94A3B8", accent = "#38BDF8", onAccent = "#0F172A",
            ok = "#10B981", okBg = "#064E3B", okText = "#A7F3D0",
            err = "#B91C1C", errBg = "#450A0A", errText = "#FECACA"
        ),
        AppTheme(
            id = "paper", label = "Warm Paper (Daylight)",
            bg = "#F1F5F9", card = "#FFFFFF", cardAlt = "#E2E8F0", border = "#CBD5E1",
            text = "#0F172A", muted = "#475569", accent = "#D97706", onAccent = "#FFFFFF",
            ok = "#059669", okBg = "#D1FAE5", okText = "#065F46",
            err = "#DC2626", errBg = "#FEE2E2", errText = "#991B1B"
        )
    )

    fun byId(id: String): AppTheme = ALL.firstOrNull { it.id == id } ?: ALL.first()
}

object StreamHolder {
    var activeConn: UsbDeviceConnection? = null
    var tuner: DualHdTuner? = null
    var selectedTuner: Int = 0
    val alertTunerIndex: Int get() = if (selectedTuner == 0) 1 else 0
    var fwBytes: ByteArray? = null
    var fwSource: String = ""
    var fwReadyByTuner: BooleanArray = booleanArrayOf(false, false)
    var fwReady: Boolean
        get() = fwReadyByTuner[selectedTuner]
        set(v) { fwReadyByTuner[selectedTuner] = v }
    @Volatile var isUsbOpening: Boolean = false
    var stations: List<KnoxvilleStation> = emptyList()
    var areaLabel: String = ""
    var activeStationMajor: Int? = null
    var activeStationRf: Int? = null
    var activeLabel: String = ""
    var activeLocked: Boolean = false
    var alertStationRf: Int? = null
    var alertLabel: String = ""
    var alertLocked: Boolean = false
    @Volatile var isAlertTuning: Boolean = false
    @Volatile var isDiagRunning: Boolean = false
    var alertRfLine: String = "Alert Tuner: idle"
    var lastAlertStatsLine: String = "Alert tuner idle"
    var lastAlertEpInfo: String = ""
    /** false = TV tab controls primary (T0/8080); true = TV tab controls secondary (T1/8081) */
    var controlSecondary: Boolean = false
    var subchannels: List<SubchannelInfo> = emptyList()
    var selectedProgramNumber: Int? = null
    var alertSubchannels: List<SubchannelInfo> = emptyList()
    var alertSelectedProgramNumber: Int? = null
    @Volatile var isTuning: Boolean = false
    @Volatile var isScanning: Boolean = false
    var lastStatusLine: String = "Plug in WinTV-dualHD & load firmware to begin."
    var lastRfLine: String = "Signal: waiting for channel"
    var lastStatsLine: String = "Stream idle"
    @Volatile var onStatusListener: ((String) -> Unit)? = null
    @Volatile var onStatsListener: ((String) -> Unit)? = null
    @Volatile var onUiRefreshListener: (() -> Unit)? = null
    @Volatile var onSubchannelsListener: (() -> Unit)? = null
    @Volatile var onEasListener: ((EasAlert) -> Unit)? = null
    @Volatile var onEpgListener: ((Int) -> Unit)? = null
    @Volatile var onWarnListener: ((WarnStatus) -> Unit)? = null
    var lastWarnStatus: WarnStatus = WarnStatus(0L, 0L, 0L, 0L, 0L, 0, false, "")
    var activeTab: String = "TV"
    var warnRecordDesired: Boolean = false
    var selectedAlertKey: String? = null
    var alertsRealOnly: Boolean = false
    val liveServer = LiveTsServer(8080)
    val alertServer = LiveTsServer(8081)
}

class MainActivity : Activity() {
    companion object {
        private const val ACTION_USB_PERMISSION = "com.dualhdlab.live.USB_PERMISSION"
        private const val EXTRA_OPEN_TAB = "open_tab"
        private const val CH_REAL_ALERTS = "cmac_real_alerts"
        private const val CH_SYSTEM_TESTS = "cmac_system_tests"
        private const val REQ_PICK_FW = 1001
        private const val REQ_SAVE_WARN_BIN = 1002
        private const val REQ_NOTIF_PERM = 1003
        private const val FW_NAME = "dvb-tuner-si2157-a30-01.fw"
        private const val CRASH_FILE = "last_crash.txt"
        private const val TUNER0_COLOR = "#F59E0B"
        private const val TUNER1_COLOR = "#38BDF8"
    }

    private fun tunerColor(idx: Int): String = if (idx == 0) TUNER0_COLOR else TUNER1_COLOR
    private fun tunerName(idx: Int): String = if (idx == 0) "T0 Orange" else "T1 Blue"

    private lateinit var usbManager: UsbManager
    private lateinit var theme: AppTheme
    private lateinit var statusView: TextView
    private lateinit var areaView: TextView
    private lateinit var nowPlayingView: TextView
    private lateinit var rfView: TextView
    private lateinit var statsView: TextView
    private lateinit var dualTunerRow: LinearLayout
    private lateinit var t0BadgeView: TextView
    private lateinit var t1BadgeView: TextView
    private lateinit var layoutGridBtn: Button
    private lateinit var layoutListBtn: Button
    private lateinit var layoutCompactBtn: Button
    private lateinit var subchannelRow: LinearLayout
    private lateinit var subchannelScroll: HorizontalScrollView
    private lateinit var playlistBtn: Button
    private lateinit var connectBtn: Button
    private lateinit var ejectBtn: Button
    private lateinit var openPlayerBtn: Button
    private lateinit var virtualInput: EditText
    private lateinit var stationGrid: LinearLayout
    private lateinit var managePanel: LinearLayout
    private lateinit var fwBannerView: TextView
    private lateinit var devDiagSection: LinearLayout
    private lateinit var autoPbsBtn: Button
    private lateinit var addMajorInput: EditText
    private lateinit var addNameInput: EditText
    private lateinit var addRfInput: EditText
    private lateinit var easSummaryView: TextView
    private lateinit var tabTvBtn: Button
    private lateinit var tabGuideBtn: Button
    private lateinit var tabEasBtn: Button
    private lateinit var tvTabContainer: LinearLayout
    private lateinit var guideTabContainer: LinearLayout
    private lateinit var guideListContainer: LinearLayout
    private lateinit var guideHeaderView: TextView
    private lateinit var easTabContainer: LinearLayout
    private lateinit var warnStatusView: TextView
    private lateinit var warnPreviewView: TextView
    private lateinit var warnRecordBtn: Button
    private lateinit var warnSaveBtn: Button
    private lateinit var alertRadioStatusView: TextView
    private lateinit var usAlertMapView: UsAlertMapView
    private lateinit var mapSummaryView: TextView
    private lateinit var mapShowTestsBtn: Button
    private lateinit var pinQuickLookCard: LinearLayout
    private lateinit var alertFilterAllBtn: Button
    private lateinit var alertFilterRealBtn: Button
    private lateinit var alertCardsContainer: LinearLayout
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
                if (granted && device != null) openAndAutoPrepare(device, allowAutoTune = true)
                else setStatus("USB permission denied.")
            } else if (intent?.action == UsbManager.ACTION_USB_DEVICE_DETACHED) {
                stopAllStreaming()
                StreamHolder.tuner?.close()
                StreamHolder.tuner = null
                StreamHolder.activeConn = null
                StreamHolder.fwReadyByTuner = booleanArrayOf(false, false)
                StreamHolder.isUsbOpening = false
                StreamHolder.isTuning = false
                StreamHolder.isAlertTuning = false
                StreamHolder.isScanning = false
                StreamHolder.activeLocked = false
                StreamHolder.alertLocked = false
                StreamHolder.alertStationRf = null
                StreamHolder.alertLabel = ""
                StreamHolder.lastAlertStatsLine = "Alert tuner idle"
                StreamHolder.lastAlertEpInfo = ""
                StreamHolder.subchannels = emptyList()
                StreamHolder.selectedProgramNumber = null
                StreamHolder.alertSubchannels = emptyList()
                StreamHolder.alertSelectedProgramNumber = null
                updateSelectionUi()
                setStatus("USB tuner disconnected.")
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val prevHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                File(filesDir, CRASH_FILE).writeText("${e.javaClass.simpleName}: ${e.message}")
            } catch (_: Exception) {}
            prevHandler?.uncaughtException(t, e)
        }

        theme = AppThemes.byId(AppPrefs.getTheme(this))
        usbManager = getSystemService(Context.USB_SERVICE) as UsbManager
        StreamHolder.liveServer.leadInSeconds = AppPrefs.getLeadInSeconds(this)

        StreamHolder.stations = KnoxvilleStations.load(this)
        StreamHolder.areaLabel = KnoxvilleStations.loadAreaLabel(this)

        // Restore last used channel selection only if user already has saved channels
        if (StreamHolder.activeStationRf == null && StreamHolder.stations.isNotEmpty()) {
            val lastRf = AppPrefs.getLastChannelRf(this)
            val lastSt = StreamHolder.stations.firstOrNull { it.rfChannel == lastRf }
            if (lastSt != null) {
                StreamHolder.activeStationMajor = lastSt.virtualMajor
                StreamHolder.activeStationRf = lastSt.rfChannel
                StreamHolder.activeLabel = "${lastSt.virtualMajor} ${lastSt.callsign} (${lastSt.network}) · RF ${lastSt.rfChannel}"
            }
        }

        // Auto-load bundled firmware from assets/ if present, otherwise cached filesDir
        if (StreamHolder.fwBytes == null) {
            try {
                val bundled = assets.open(FW_NAME).use { it.readBytes() }
                if (bundled.isNotEmpty() && bundled.size % 17 == 0) {
                    StreamHolder.fwBytes = bundled
                    StreamHolder.fwSource = "Bundled FW ready (${bundled.size}B)"
                }
            } catch (_: Exception) {
                val cached = File(filesDir, FW_NAME)
                if (cached.exists() && cached.length() > 0L && cached.length() % 17L == 0L) {
                    StreamHolder.fwBytes = cached.readBytes()
                    StreamHolder.fwSource = "Cached FW ready (${cached.length()}B)"
                }
            }
        }

        val crashFile = File(filesDir, CRASH_FILE)
        if (crashFile.exists()) {
            val txt = crashFile.readText().take(160)
            crashFile.delete()
            StreamHolder.lastStatusLine = "Last exit: $txt"
        }

        buildUi()

        val filter = IntentFilter().apply {
            addAction(ACTION_USB_PERMISSION)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(usbReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(usbReceiver, filter)
        }

        // Ensure Android 13–15 notification permission for background IPAWS/CMAC alerts
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIF_PERM)
            }
        }
        intent?.getStringExtra(EXTRA_OPEN_TAB)?.let {
            StreamHolder.activeTab = it
            applyActiveTab()
        }

        // Plug-and-play: automatically open & flash when plugged in and permission is granted
        tryAutoConnectUsb(allowAutoTune = intent?.action == UsbManager.ACTION_USB_DEVICE_ATTACHED)

        // First-open welcome, Grandma-friendly quick start & required firmware notice
        if (!AppPrefs.hasSeenWelcome(this)) {
            window.decorView.post { showWelcomeFirmwareDialog() }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra(EXTRA_OPEN_TAB)?.let {
            StreamHolder.activeTab = it
            applyActiveTab()
        }
        if (intent.action == UsbManager.ACTION_USB_DEVICE_ATTACHED) {
            tryAutoConnectUsb(allowAutoTune = true)
        }
    }

    override fun onResume() {
        super.onResume()
        StreamHolder.onStatusListener = { msg -> runOnUiThread { if (::statusView.isInitialized) statusView.text = msg } }
        StreamHolder.onStatsListener = { _ -> runOnUiThread { refreshStatsFooter() } }
        StreamHolder.onUiRefreshListener = { runOnUiThread { rebuildStationGrid() } }
        StreamHolder.onSubchannelsListener = { runOnUiThread { rebuildSubchannelChips() } }
        StreamHolder.onEasListener = { alert -> runOnUiThread { handleEasAlert(alert) } }
        StreamHolder.onEpgListener = { _ -> runOnUiThread { renderGuideTab() } }
        StreamHolder.onWarnListener = { st -> runOnUiThread { renderWarnStatus(st) } }
        statusView.text = StreamHolder.lastStatusLine
        rfView.text = StreamHolder.lastRfLine
        refreshStatsFooter()
        updateEasSummary()
        rebuildSubchannelChips()
        updateSelectionUi()
        renderGuideTab()
        renderWarnStatus(StreamHolder.lastWarnStatus)
        applyActiveTab()
    }

    override fun onPause() {
        super.onPause()
        StreamHolder.onStatusListener = null
        StreamHolder.onStatsListener = null
        StreamHolder.onUiRefreshListener = null
        StreamHolder.onSubchannelsListener = null
        StreamHolder.onEasListener = null
        StreamHolder.onEpgListener = null
        StreamHolder.onWarnListener = null
    }

    private var rootContentRef: LinearLayout? = null

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyResponsiveRootSizing()
        if (::stationGrid.isInitialized) rebuildStationGrid()
        if (::usAlertMapView.isInitialized) {
            val lp = usAlertMapView.layoutParams
            if (lp != null) {
                lp.height = mapHeightPx()
                usAlertMapView.layoutParams = lp
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        try { unregisterReceiver(usbReceiver) } catch (_: Exception) {}
    }

    private fun buildUi() {
        val hPad = if (isCompactScreen()) 10 else if (isLargeScreen()) 20 else 14
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor(theme.bg))
            setPadding(dp(hPad), dp(if (isCompactScreen()) 10 else 14), dp(hPad), dp(22))
        }
        rootContentRef = root

        // Clean top header bar with title + Settings gear
        val header = row()
        val titleCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val title = TextView(this).apply {
            text = "DualHD Live"
            textSize = sp(22f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor(theme.text))
        }
        statusView = TextView(this).apply {
            text = StreamHolder.lastStatusLine
            textSize = sp(12f)
            setTextColor(Color.parseColor(theme.muted))
        }
        titleCol.addView(title)
        titleCol.addView(statusView)
        header.addView(titleCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        ejectBtn = makeButton("⏏ Eject", theme.err, theme.errText) { confirmOrEjectUsb() }.apply {
            visibility = View.GONE
        }
        header.addView(ejectBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(0, 0, dp(6), 0) })
        header.addView(makeButton("⚙ Settings", theme.cardAlt, theme.text, bordered = true) { showSettingsDialog() })
        root.addView(header)
        root.addView(space(8))

        // Color-coded Dual-Tuner live strip (always visible on every tab!)
        dualTunerRow = row()
        t0BadgeView = TextView(this).apply {
            text = "● T0 Orange: idle"
            textSize = 10.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor(TUNER0_COLOR))
            background = cardDrawable(theme.card, TUNER0_COLOR, 8, strokePx = dp(1))
            setPadding(dp(8), dp(6), dp(8), dp(6))
            isClickable = true
            isFocusable = true
            setOnClickListener {
                StreamHolder.controlSecondary = false
                rebuildSubchannelChips()
                updateSelectionUi()
                setStatus("Controlling ${tunerName(StreamHolder.selectedTuner)} (port 8080) — tap any station or subchannel.")
            }
        }
        t1BadgeView = TextView(this).apply {
            text = "● T1 Blue: idle"
            textSize = 10.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor(TUNER1_COLOR))
            background = cardDrawable(theme.card, TUNER1_COLOR, 8, strokePx = dp(1))
            setPadding(dp(8), dp(6), dp(8), dp(6))
            isClickable = true
            isFocusable = true
            setOnClickListener {
                StreamHolder.controlSecondary = true
                rebuildSubchannelChips()
                updateSelectionUi()
                setStatus("Controlling ${tunerName(StreamHolder.alertTunerIndex)} (port 8081) — tap any station or subchannel.")
            }
        }
        dualTunerRow.addView(t0BadgeView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(0, 0, dp(3), 0) })
        dualTunerRow.addView(t1BadgeView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(dp(3), 0, 0, 0) })
        root.addView(dualTunerRow)
        root.addView(space(8))

        // Clean 3-tab bar: TV | Guide (Offline EPG) | EAS / WARN
        val tabBar = row()
        tabTvBtn = makeButton("TV", theme.accent, theme.onAccent) {
            StreamHolder.activeTab = "TV"
            applyActiveTab()
        }
        tabGuideBtn = makeButton("Guide", theme.cardAlt, theme.text, bordered = true) {
            StreamHolder.activeTab = "GUIDE"
            renderGuideTab()
            applyActiveTab()
        }
        tabEasBtn = makeButton("EAS / WARN", theme.cardAlt, theme.text, bordered = true) {
            StreamHolder.activeTab = "EAS"
            renderWarnStatus(activeWarnServer().getWarnStatus())
            applyActiveTab()
            maybeAutoTunePbsForAlerts()
        }
        tabBar.addView(tabTvBtn, weight1())
        tabBar.addView(tabGuideBtn, weight1())
        tabBar.addView(tabEasBtn, weight1())
        root.addView(tabBar)
        root.addView(space(8))

        fwBannerView = TextView(this).apply {
            text = "Firmware needed: Tap here to load dvb-tuner-si2157-a30-01.fw (not bundled with this app)."
            textSize = 11.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor(theme.accent))
            background = cardDrawable(theme.cardAlt, theme.accent, 10, strokePx = dp(1))
            setPadding(dp(12), dp(10), dp(12), dp(10))
            isClickable = true
            isFocusable = true
            visibility = if (StreamHolder.fwBytes == null) View.VISIBLE else View.GONE
            setOnClickListener { pickFirmware() }
        }
        root.addView(fwBannerView)
        root.addView(space(8))

        tvTabContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        // Primary plug-and-play row: USB status button + Open Player
        val primaryRow = row()
        connectBtn = makeButton("Connect USB", theme.accent, theme.onAccent) { connectUsb() }
        openPlayerBtn = makeButton("Watch Live", theme.cardAlt, theme.text, bordered = true) { openSelectedInPlayer() }
        primaryRow.addView(connectBtn, weight1())
        primaryRow.addView(openPlayerBtn, weight1())
        tvTabContainer.addView(primaryRow)
        tvTabContainer.addView(space(12))

        // Now Playing card + Subchannel picker
        val npCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = cardDrawable(theme.card, theme.border, 12)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        nowPlayingView = TextView(this).apply {
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor(theme.text))
        }
        rfView = TextView(this).apply {
            text = StreamHolder.lastRfLine
            textSize = 11.5f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.parseColor(theme.muted))
        }
        npCard.addView(nowPlayingView)
        npCard.addView(space(3))
        npCard.addView(rfView)

        subchannelRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        subchannelScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            visibility = View.GONE
            addView(subchannelRow)
        }
        npCard.addView(space(8))
        npCard.addView(subchannelScroll)
        playlistBtn = makeButton("All Subchannels (M3U Playlist)", theme.cardAlt, theme.text, bordered = true) {
            val secondary = StreamHolder.controlSecondary
            val srv = if (secondary) StreamHolder.alertServer else StreamHolder.liveServer
            val label = if (secondary) {
                StreamHolder.alertLabel.ifEmpty { "DualHD T1" }
            } else {
                StreamHolder.activeLabel.ifEmpty { "DualHD Live" }
            }
            srv.openUrl(
                this,
                srv.playlistUrl,
                "audio/x-mpegurl",
                label,
                AppPrefs.getPlayerPkg(this)
            )
        }.apply { visibility = View.GONE }
        npCard.addView(space(6))
        npCard.addView(playlistBtn)
        tvTabContainer.addView(npCard)
        tvTabContainer.addView(space(12))

        // Quick channel entry (channel, callsign, or East TN ZIP) + Manage toggle
        virtualInput = EditText(this).apply {
            hint = if (isCompactScreen()) "Ch, callsign, or TN ZIP…" else "Channel, callsign, or East TN ZIP (37902)…"
            textSize = sp(13f)
            setHintTextColor(Color.parseColor(theme.muted))
            setTextColor(Color.parseColor(theme.text))
            background = cardDrawable(theme.card, theme.border, 10)
            setPadding(dp(if (isCompactScreen()) 9 else 12), dp(if (isCompactScreen()) 8 else 10), dp(if (isCompactScreen()) 9 else 12), dp(if (isCompactScreen()) 8 else 10))
            setSingleLine(true)
        }
        val tuneBtn = makeButton("Tune", theme.accent, theme.onAccent) { handleSearchTune() }
        val manageBtn = makeButton("Manage", theme.cardAlt, theme.text, bordered = true) {
            managePanel.visibility = if (managePanel.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }
        if (screenWidthDp() < 340) {
            tvTabContainer.addView(virtualInput, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            tvTabContainer.addView(space(6))
            val btnRow = row()
            btnRow.addView(tuneBtn, weight1())
            btnRow.addView(manageBtn, weight1())
            tvTabContainer.addView(btnRow)
        } else {
            val searchRow = row()
            searchRow.addView(virtualInput, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.8f))
            searchRow.addView(tuneBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(dp(6), 0, 0, 0) })
            searchRow.addView(manageBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(dp(6), 0, 0, 0) })
            tvTabContainer.addView(searchRow)
        }
        tvTabContainer.addView(space(8))

        // Collapsible Manage panel: Scan, RabbitEars/FCC, Manual Add, Clear
        // (General US ZIP city-label tool disabled/kept in code for later; East TN ZIPs work directly in the Tune box.)
        managePanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            background = cardDrawable(theme.card, theme.border, 12)
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }

        val scanRow = row()
        scanRow.addView(makeButton("Scan Airwaves (RF 2–36)", theme.accent, theme.onAccent) { scanAirwaves() }, weight1())
        managePanel.addView(scanRow)
        managePanel.addView(space(6))
        val mapRow = row()
        mapRow.addView(makeButton("RabbitEars Map", theme.cardAlt, theme.text, bordered = true) {
            openWeb("https://www.rabbitears.info/searchmap.php")
        }, weight1())
        mapRow.addView(makeButton("FCC DTV Maps", theme.cardAlt, theme.text, bordered = true) {
            openWeb("https://www.fcc.gov/media/engineering/dtvmaps")
        }, weight1())
        managePanel.addView(mapRow)
        managePanel.addView(space(10))

        managePanel.addView(TextView(this).apply {
            text = "Add Channel Manually (FCC RF 2–36)"
            textSize = 11.5f
            setTextColor(Color.parseColor(theme.muted))
        })
        managePanel.addView(space(5))
        addMajorInput = makeSmallInput("Virt #", InputType.TYPE_CLASS_NUMBER)
        addNameInput = makeSmallInput("Name (e.g. WJHL)", InputType.TYPE_CLASS_TEXT)
        addRfInput = makeSmallInput("RF 2–36", InputType.TYPE_CLASS_NUMBER)
        val addRow = row()
        addRow.addView(addMajorInput, weight1())
        addRow.addView(addNameInput, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.5f).apply { setMargins(dp(3), 0, dp(3), 0) })
        addRow.addView(addRfInput, weight1())
        managePanel.addView(addRow)
        managePanel.addView(space(6))
        val addBtnRow = row()
        addBtnRow.addView(makeButton("Add Channel", theme.ok, "#052E16") { addManualChannel() }, weight1())
        addBtnRow.addView(makeButton("Clear Channels", theme.cardAlt, theme.errText, bordered = true) {
            confirmClearChannels()
        }, weight1())
        managePanel.addView(addBtnRow)
        managePanel.addView(space(8))
        managePanel.addView(TextView(this).apply {
            text = "East TN tip: Type any 377xx / 378xx / 379xx ZIP in the Tune box to load Knoxville channels. Hold any channel tile to reorder or remove. Analog FM/NOAA requires an RTL-SDR dongle."
            textSize = 10.5f
            setTextColor(Color.parseColor(theme.muted))
        })
        tvTabContainer.addView(managePanel)
        tvTabContainer.addView(space(10))

        // Area header + Channel Grid
        val areaHeader = row()
        areaView = TextView(this).apply {
            text = StreamHolder.areaLabel
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor(theme.muted))
        }
        easSummaryView = TextView(this).apply {
            text = "EAS: 0"
            textSize = 11f
            setTextColor(Color.parseColor(theme.muted))
            setOnClickListener { showEasLogDialog() }
        }
        areaHeader.addView(areaView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        areaHeader.addView(easSummaryView)
        tvTabContainer.addView(areaHeader)
        tvTabContainer.addView(space(6))

        // Compact layout switcher for less-cluttered large markets
        val layoutRow = row()
        layoutGridBtn = makeButton("Grid", theme.accent, theme.onAccent) {
            AppPrefs.setChannelLayout(this, "GRID")
            rebuildStationGrid()
        }
        layoutListBtn = makeButton("List", theme.cardAlt, theme.text, bordered = true) {
            AppPrefs.setChannelLayout(this, "LIST")
            rebuildStationGrid()
        }
        layoutCompactBtn = makeButton("Compact", theme.cardAlt, theme.text, bordered = true) {
            AppPrefs.setChannelLayout(this, "COMPACT")
            rebuildStationGrid()
        }
        layoutRow.addView(layoutGridBtn, weight1())
        layoutRow.addView(layoutListBtn, weight1())
        layoutRow.addView(layoutCompactBtn, weight1())
        tvTabContainer.addView(layoutRow)
        tvTabContainer.addView(space(3))
        tvTabContainer.addView(TextView(this).apply {
            text = "Hold any channel to reorder or remove it."
            textSize = 10.5f
            setTextColor(Color.parseColor(theme.muted))
        })
        tvTabContainer.addView(space(6))

        stationGrid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        tvTabContainer.addView(stationGrid)
        root.addView(tvTabContainer)

        // Offline Guide Tab (next 3 programs per station/subchannel)
        guideTabContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        val gTop = row()
        guideHeaderView = TextView(this).apply {
            text = "Offline TV Guide (Next 3)"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor(theme.text))
        }
        gTop.addView(guideHeaderView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        gTop.addView(makeButton("Refresh", theme.cardAlt, theme.text, bordered = true) { renderGuideTab() })
        gTop.addView(makeButton("Clear", theme.cardAlt, theme.errText, bordered = true) {
            EpgStore.clear(this)
            renderGuideTab()
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(dp(6), 0, 0, 0) })
        guideTabContainer.addView(gTop)
        guideTabContainer.addView(space(8))
        guideListContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        guideTabContainer.addView(guideListContainer)
        root.addView(guideTabContainer)

        // EAS / PBS WARN Nationwide Alert Radio Tab (no VLC needed)
        easTabContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }

        // 1. Alert Radio Mode Card (auto-tunes PBS silently without VLC)
        val radioCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = cardDrawable(theme.card, theme.border, 12)
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        radioCard.addView(TextView(this).apply {
            text = "Nationwide Alert Radio · PBS PID 0x0911"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor(theme.text))
        })
        radioCard.addView(space(3))
        alertRadioStatusView = TextView(this).apply {
            text = "Monitors nationwide PBS Ku-band alerts without VLC. For awareness only — not for life or property safety."
            textSize = 11f
            setTextColor(Color.parseColor(theme.muted))
        }
        radioCard.addView(alertRadioStatusView)

        // Experimental T1 / Developer Debug section (HIDDEN unless unlocked in Settings with code 9999)
        devDiagSection = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = if (AppPrefs.isDevModeEnabled(this@MainActivity)) View.VISIBLE else View.GONE
        }
        devDiagSection.addView(space(8))
        devDiagSection.addView(TextView(this).apply {
            text = "Experimental T1 Debug Tools (Dev Mode ON)"
            textSize = 10.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor(theme.accent))
        })
        devDiagSection.addView(space(4))
        autoPbsBtn = makeButton(
            if (AppPrefs.getDualPbsAutoMonitor(this)) "T1 PBS: ON" else "T1 PBS: FREE",
            theme.cardAlt,
            theme.text,
            bordered = true
        ) {}
        autoPbsBtn.setOnClickListener {
            val next = !AppPrefs.getDualPbsAutoMonitor(this)
            AppPrefs.setDualPbsAutoMonitor(this, next)
            AppPrefs.setAlertRadioAutoPbs(this, next)
            autoPbsBtn.text = if (next) "T1 PBS: ON" else "T1 PBS: FREE"
            if (next) {
                setStatus("Experimental T1 PBS monitor enabled — tuning PBS…")
                tuneBestPbsStation(manual = true)
            } else {
                StreamHolder.alertServer.stop()
                StreamHolder.alertLocked = false
                StreamHolder.alertStationRf = null
                StreamHolder.alertLabel = ""
                StreamHolder.lastAlertStatsLine = "Alert tuner idle"
                StreamHolder.lastAlertEpInfo = ""
                StreamHolder.alertSubchannels = emptyList()
                StreamHolder.alertSelectedProgramNumber = null
                rebuildSubchannelChips()
                renderWarnStatus(activeWarnServer().getWarnStatus())
                updateSelectionUi()
                setStatus("Secondary tuner released.")
            }
        }
        devDiagSection.addView(autoPbsBtn)
        devDiagSection.addView(space(6))
        val diagRow = row()
        diagRow.addView(makeButton("Auto-Diag", theme.cardAlt, theme.text, bordered = true) {
            runT1Diagnostics()
        }, weight1())
        diagRow.addView(makeButton("Paste Script", theme.cardAlt, theme.text, bordered = true) {
            showT1RegisterLab()
        }, weight1())
        devDiagSection.addView(diagRow)
        radioCard.addView(devDiagSection)
        easTabContainer.addView(radioCard)
        easTabContainer.addView(space(10))

        // 2. Minimalist Offline USA Alert Map Card
        val mapCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = cardDrawable(theme.card, theme.border, 12)
            setPadding(dp(10), dp(10), dp(10), dp(10))
        }
        val mapTop = row()
        mapSummaryView = TextView(this).apply {
            text = "USA Alert Map · 0 pins"
            textSize = 12.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor(theme.text))
        }
        mapTop.addView(mapSummaryView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        mapShowTestsBtn = makeButton(
            if (AppPrefs.getShowTestsOnMap(this)) "Tests: ON" else "Tests: OFF",
            theme.cardAlt,
            theme.text,
            bordered = true
        ) {
            val next = !AppPrefs.getShowTestsOnMap(this)
            AppPrefs.setShowTestsOnMap(this, next)
            mapShowTestsBtn.text = if (next) "Tests: ON" else "Tests: OFF"
            renderAlertMapAndList()
        }
        mapTop.addView(mapShowTestsBtn)
        mapCard.addView(mapTop)
        mapCard.addView(space(6))
        usAlertMapView = UsAlertMapView(this).apply {
            background = cardDrawable(theme.bg, theme.border, 8)
            setThemeColors(
                bg = theme.bg,
                land = theme.cardAlt,
                border = theme.border,
                grid = theme.border,
                realPin = "#EF4444",
                testPin = "#38BDF8",
                selectedRing = theme.accent,
                label = theme.text
            )
            onPinSelected = { alert ->
                StreamHolder.selectedAlertKey = alert.dedupeKey.ifEmpty { alert.eventId.toString() }
                renderPinQuickLook(alert)
            }
        }
        mapCard.addView(usAlertMapView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, mapHeightPx()))
        mapCard.addView(space(4))
        mapCard.addView(TextView(this).apply {
            text = "● Red = Alert   ● Blue = Link Test   · Tap any pin for quick info"
            textSize = 10.5f
            setTextColor(Color.parseColor(theme.muted))
        })
        mapCard.addView(space(6))
        pinQuickLookCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = cardDrawable(theme.bg, theme.border, 8)
            setPadding(dp(10), dp(8), dp(10), dp(8))
            visibility = View.GONE
        }
        mapCard.addView(pinQuickLookCard)
        easTabContainer.addView(mapCard)
        easTabContainer.addView(space(10))

        // 3. Structured Alerts List Card (Area, Type/Code, Length, Text, URLs + Full Raw Info)
        val logCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = cardDrawable(theme.card, theme.border, 12)
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        val logTop = row()
        logTop.addView(TextView(this).apply {
            text = "Received Alerts"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor(theme.text))
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        alertFilterAllBtn = makeButton("All", theme.accent, theme.onAccent) {
            StreamHolder.alertsRealOnly = false
            renderAlertMapAndList()
        }
        alertFilterRealBtn = makeButton("Real", theme.cardAlt, theme.text, bordered = true) {
            StreamHolder.alertsRealOnly = true
            renderAlertMapAndList()
        }
        logTop.addView(alertFilterAllBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(0, 0, dp(4), 0) })
        logTop.addView(alertFilterRealBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(0, 0, dp(4), 0) })
        logTop.addView(makeButton("Clear", theme.cardAlt, theme.errText, bordered = true) {
            confirmClearAlerts()
        })
        logCard.addView(logTop)
        logCard.addView(space(8))
        alertCardsContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        logCard.addView(alertCardsContainer)
        easTabContainer.addView(logCard)
        easTabContainer.addView(space(10))

        // 4. Raw PID 0x0911 Diagnostics & .bin Recorder Card
        val warnCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = cardDrawable(theme.card, theme.border, 12)
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        warnCard.addView(TextView(this).apply {
            text = "PID 0x0911 Monitor & Recorder"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor(theme.text))
        })
        warnCard.addView(space(4))
        warnStatusView = TextView(this).apply {
            text = "0x0911: 0 pkts · Saved: 0 B"
            textSize = 11.5f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.parseColor(theme.muted))
        }
        warnCard.addView(warnStatusView)
        warnCard.addView(space(6))
        warnPreviewView = TextView(this).apply {
            text = "Waiting for PID 0x0911 frames…"
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.parseColor(theme.text))
            background = cardDrawable(theme.bg, theme.border, 8)
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        warnCard.addView(warnPreviewView)
        warnCard.addView(space(8))
        val warnBtns = row()
        warnRecordBtn = makeButton("Record PID 911 (.bin)", theme.accent, theme.onAccent) {
            val next = !StreamHolder.warnRecordDesired
            StreamHolder.warnRecordDesired = next
            StreamHolder.liveServer.setWarnRecording(next)
            StreamHolder.alertServer.setWarnRecording(next)
            renderWarnStatus(activeWarnServer().getWarnStatus())
            setStatus(if (next) "Recording PID 0x0911 raw packets…" else "Stopped PID 911 recording.")
        }
        warnSaveBtn = makeButton("Save .bin", theme.cardAlt, theme.text, bordered = true) { saveWarnBin() }
        warnBtns.addView(warnRecordBtn, weight1())
        warnBtns.addView(warnSaveBtn, weight1())
        warnCard.addView(warnBtns)
        easTabContainer.addView(warnCard)
        root.addView(easTabContainer)

        // Subtle footer with live technical throughput
        statsView = TextView(this).apply {
            text = StreamHolder.lastStatsLine
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.parseColor(theme.muted))
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, dp(8), 0, 0)
        }
        root.addView(statsView)

        val centeredHost = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor(theme.bg))
        }
        centeredHost.addView(root, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL))
        applyResponsiveRootSizing()

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(Color.parseColor(theme.bg))
            addView(centeredHost)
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

        updateEasSummary()
        rebuildStationGrid()
        rebuildSubchannelChips()
        updateSelectionUi()
        renderGuideTab()
        renderWarnStatus(StreamHolder.lastWarnStatus)
        applyActiveTab()
    }

    private fun applyActiveTab() {
        if (!::tvTabContainer.isInitialized || !::guideTabContainer.isInitialized || !::easTabContainer.isInitialized) return
        val tab = StreamHolder.activeTab
        tvTabContainer.visibility = if (tab == "TV") View.VISIBLE else View.GONE
        guideTabContainer.visibility = if (tab == "GUIDE") View.VISIBLE else View.GONE
        easTabContainer.visibility = if (tab == "EAS") View.VISIBLE else View.GONE

        fun styleTab(btn: Button, active: Boolean) {
            if (active) {
                btn.background = cardDrawable(theme.accent, theme.accent, 10)
                btn.setTextColor(Color.parseColor(theme.onAccent))
            } else {
                btn.background = cardDrawable(theme.cardAlt, theme.border, 10)
                btn.setTextColor(Color.parseColor(theme.text))
            }
        }
        styleTab(tabTvBtn, tab == "TV")
        styleTab(tabGuideBtn, tab == "GUIDE")
        styleTab(tabEasBtn, tab == "EAS")
    }

    private fun renderGuideTab() {
        if (!::guideListContainer.isInitialized || !::guideHeaderView.isInitialized) return
        guideListContainer.removeAllViews()
        val nowMs = System.currentTimeMillis()
        val all = EpgStore.loadAll(this)
        val timeFmt = SimpleDateFormat("h:mm a", Locale.US)

        if (all.isEmpty()) {
            guideHeaderView.text = "Offline TV Guide (0 channels cached)"
            val emptyCard = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = cardDrawable(theme.card, theme.border, 12)
                setPadding(dp(14), dp(14), dp(14), dp(14))
            }
            emptyCard.addView(TextView(this).apply {
                text = "No schedule cached yet.\n\nTune any station on the TV tab for ~15–30 seconds and its next 3 programs (title & description) will save here automatically for offline viewing."
                textSize = 12f
                setTextColor(Color.parseColor(theme.muted))
            })
            guideListContainer.addView(emptyCard)
            return
        }

        guideHeaderView.text = "Offline Guide (${all.size} channels cached)"
        all.entries.sortedBy { it.key }.forEach { (chLabel, events) ->
            val upcoming = events.filter { it.endTimeMs > nowMs - 60_000L }.sortedBy { it.startTimeMs }.take(3)
            if (upcoming.isEmpty()) return@forEach
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = cardDrawable(theme.card, theme.border, 12)
                setPadding(dp(12), dp(10), dp(12), dp(10))
            }
            card.addView(TextView(this).apply {
                text = chLabel
                textSize = 13f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.parseColor(theme.accent))
            })
            upcoming.forEach { ev ->
                card.addView(space(6))
                val range = "${timeFmt.format(Date(ev.startTimeMs))} – ${timeFmt.format(Date(ev.endTimeMs))}"
                card.addView(TextView(this).apply {
                    text = "$range  ·  ${ev.title}"
                    textSize = 12f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(Color.parseColor(theme.text))
                })
                if (ev.description.isNotBlank()) {
                    card.addView(TextView(this).apply {
                        text = ev.description
                        textSize = 11f
                        setTextColor(Color.parseColor(theme.muted))
                    })
                }
            }
            guideListContainer.addView(card)
            guideListContainer.addView(space(8))
        }
    }

    private fun renderWarnStatus(st: WarnStatus) {
        StreamHolder.lastWarnStatus = st
        if (::warnStatusView.isInitialized) {
            val tf = SimpleDateFormat("HH:mm:ss", Locale.US)
            val seen = if (st.lastSeenMs > 0L) tf.format(Date(st.lastSeenMs)) else "never"
            val hbTime = if (st.lastHeartbeatMs > 0L) tf.format(Date(st.lastHeartbeatMs)) else "none"
            val srcLine = if (activeWarnServer() === StreamHolder.alertServer) {
                val epBit = if (StreamHolder.lastAlertEpInfo.isNotBlank()) " · ${StreamHolder.lastAlertEpInfo}" else ""
                "Source: ${tunerName(StreamHolder.alertTunerIndex)} · ${StreamHolder.lastAlertStatsLine}$epBit\n"
            } else {
                "Source: ${tunerName(StreamHolder.selectedTuner)} · ${StreamHolder.lastStatsLine}\n"
            }
            warnStatusView.text = srcLine +
                "0x0911: ${st.pid0911Packets} pkts\n" +
                "Heartbeats: ${st.heartbeatCount} (last $hbTime) · CMAC: ${st.cmacCount}\n" +
                "Last pkt: $seen · Saved buf: ${st.recordedBytes} B"
        }
        if (::alertRadioStatusView.isInitialized) {
            val tuningLine = when {
                StreamHolder.tuner == null -> "Connect your USB tuner to monitor PBS WARN PID 0x0911 (no VLC required)."
                StreamHolder.isAlertTuning -> "Tuning ${tunerName(StreamHolder.alertTunerIndex)} → ${StreamHolder.alertLabel}…"
                StreamHolder.alertLocked -> "${tunerName(StreamHolder.alertTunerIndex)}: ${StreamHolder.alertLabel}\n${StreamHolder.alertRfLine} · ${StreamHolder.lastAlertStatsLine}"
                StreamHolder.isTuning -> "Tuning ${StreamHolder.activeLabel}…"
                StreamHolder.activeLocked && (isPbsLabel(StreamHolder.activeLabel) || st.pid0911Packets > 0L) -> "Monitoring WARN (PID 0x0911) on ${StreamHolder.activeLabel} · VLC optional · Awareness only (not for life/property safety)."
                StreamHolder.activeLocked -> "Tuned to ${StreamHolder.activeLabel} — listening automatically for PID 0x0911 WARN alerts."
                else -> "USB ready — tune any local PBS channel on T0 to listen for PID 0x0911 WARN alerts."
            }
            alertRadioStatusView.text = tuningLine
        }
        if (::warnPreviewView.isInitialized) {
            warnPreviewView.text = if (st.recentText.isNotBlank()) {
                st.recentText
            } else {
                "Listening automatically on whichever channel is tuned for PID 0x0911 packets (carried by most local PBS stations)."
            }
        }
        if (::warnRecordBtn.isInitialized) {
            if (StreamHolder.warnRecordDesired) {
                warnRecordBtn.text = "Stop Recording"
                warnRecordBtn.background = cardDrawable(theme.err, theme.err, 10)
                warnRecordBtn.setTextColor(Color.parseColor(theme.errText))
            } else {
                warnRecordBtn.text = "Record PID 911 (.bin)"
                warnRecordBtn.background = cardDrawable(theme.accent, theme.accent, 10)
                warnRecordBtn.setTextColor(Color.parseColor(theme.onAccent))
            }
        }
        renderAlertMapAndList()
    }

    private fun isPbsLabel(label: String): Boolean {
        return label.contains("PBS", ignoreCase = true) ||
            label.contains("WKOP", ignoreCase = true) ||
            label.contains("WETP", ignoreCase = true)
    }

    private fun activeWarnServer(): LiveTsServer {
        val t0Pbs = StreamHolder.activeLocked && isPbsLabel(StreamHolder.activeLabel)
        val t1Pbs = StreamHolder.alertLocked && isPbsLabel(StreamHolder.alertLabel)
        return when {
            t0Pbs && !t1Pbs -> StreamHolder.liveServer
            t1Pbs -> StreamHolder.alertServer
            StreamHolder.alertLocked || StreamHolder.isAlertTuning || StreamHolder.alertLabel.isNotEmpty() -> StreamHolder.alertServer
            else -> StreamHolder.liveServer
        }
    }

    private fun confirmClearAlerts() {
        AlertDialog.Builder(this)
            .setTitle("Clear All Alerts?")
            .setMessage("Remove all saved alerts and map pins? This cannot be undone.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Clear All") { _, _ ->
                WarnAlertStore.clear(this)
                AppPrefs.clearEasLog(this)
                StreamHolder.selectedAlertKey = null
                updateEasSummary()
                renderAlertMapAndList()
                setStatus("All saved alerts cleared.")
            }
            .show()
    }

    private fun maybeAutoTunePbsForAlerts() {
        if (!AppPrefs.getAlertRadioAutoPbs(this) && !AppPrefs.getDualPbsAutoMonitor(this)) return
        if (StreamHolder.tuner == null || StreamHolder.isUsbOpening) return
        if (StreamHolder.alertLocked || StreamHolder.isAlertTuning) return
        if (!AppPrefs.getDualPbsAutoMonitor(this) && (StreamHolder.activeLocked || StreamHolder.isTuning || StreamHolder.isScanning)) return
        tuneBestPbsStation(manual = false)
    }

    private fun tuneBestPbsStation(manual: Boolean) {
        val t = StreamHolder.tuner ?: run {
            if (manual) setStatus("Connect WinTV-dualHD USB first.")
            return
        }
        val conn = StreamHolder.activeConn ?: return
        val pbs = StreamHolder.stations.firstOrNull { it.callsign.equals("WKOP", ignoreCase = true) }
            ?: StreamHolder.stations.firstOrNull { it.callsign.equals("WETP", ignoreCase = true) }
            ?: StreamHolder.stations.firstOrNull { it.network.contains("PBS", ignoreCase = true) }
        if (pbs == null) {
            if (manual) setStatus("No PBS station in your list yet — add one on the TV tab.")
            return
        }
        // Protect existing streams: if PBS is already locked on either tuner, don't clobber the other tuner!
        if (StreamHolder.activeLocked && isPbsLabel(StreamHolder.activeLabel)) {
            if (manual) {
                setStatus("${tunerName(StreamHolder.selectedTuner)} is already tuned to PBS alerts — keeping other tuner alive.")
            }
            renderWarnStatus(activeWarnServer().getWarnStatus())
            return
        }
        if (StreamHolder.alertLocked && isPbsLabel(StreamHolder.alertLabel)) {
            if (manual) {
                setStatus("${tunerName(StreamHolder.alertTunerIndex)} is already tuned to PBS alerts.")
            }
            renderWarnStatus(activeWarnServer().getWarnStatus())
            return
        }
        // Use the dedicated secondary tuner when Dual-Tuner PBS mode is enabled (unless it's busy on a non-PBS TV channel and T0 is idle).
        val t1BusyNonPbs = StreamHolder.alertLocked && !isPbsLabel(StreamHolder.alertLabel)
        val t0Idle = !StreamHolder.activeLocked && !StreamHolder.isTuning
        if (!AppPrefs.getDualPbsAutoMonitor(this) || (t1BusyNonPbs && t0Idle)) {
            if (StreamHolder.isTuning || StreamHolder.isScanning) {
                if (manual) setStatus("Already tuning — one moment…")
                return
            }
            setStatus("Alert Radio: tuning ${pbs.callsign} (${pbs.virtualMajor}) on ${tunerName(StreamHolder.selectedTuner)}…")
            tuneAndStream(pbs)
            return
        }
        if (StreamHolder.isAlertTuning || StreamHolder.isScanning) {
            if (manual) setStatus("Alert tuner is busy — one moment…")
            return
        }
        val alertIdx = StreamHolder.alertTunerIndex
        val fw = StreamHolder.fwBytes
        val label = "${pbs.virtualMajor} ${pbs.callsign} (PBS Alerts) · RF ${pbs.rfChannel}"
        StreamHolder.alertStationRf = pbs.rfChannel
        StreamHolder.alertLabel = label
        StreamHolder.alertLocked = false
        StreamHolder.alertSubchannels = emptyList()
        StreamHolder.alertSelectedProgramNumber = null
        StreamHolder.isAlertTuning = true
        rebuildSubchannelChips()
        updateSelectionUi()
        thread {
            try {
                StreamHolder.alertServer.stop()
                if (!StreamHolder.fwReadyByTuner[alertIdx] && fw != null) {
                    setStatus("Flashing ${tunerName(alertIdx)} for PBS alerts…")
                    t.flashSi2157Firmware(alertIdx, fw) { d, tot ->
                        setStatus("Flashing T$alertIdx FW $d/$tot…")
                    }
                    StreamHolder.fwReadyByTuner[alertIdx] = true
                }
                val m70 = AppPrefs.getT1Mpeg70(this)
                val m71 = AppPrefs.getT1Mpeg71(this)
                val pktSz = AppPrefs.getT1PktSize(this).let { if (it >= 0) it else 0x40 }
                t.t1BridgeR5c = AppPrefs.getT1BridgeR5c(this)
                t.t1BridgeR5f = AppPrefs.getT1BridgeR5f(this)
                t.t1BridgeR50 = AppPrefs.getT1BridgeR50(this)
                t.t1BridgeR0d = AppPrefs.getT1BridgeR0d(this)
                t.t1CustomEm = AppPrefs.parseRegPairs(AppPrefs.getT1CustomEm(this))
                t.t1CustomLg = AppPrefs.parseRegPairs(AppPrefs.getT1CustomLg(this))
                t.t1UseAlt1 = AppPrefs.getT1UseAlt1(this)
                setStatus("Alert Radio (${tunerName(alertIdx)}): tuning ${pbs.callsign}…")
                val report = t.tuneAtsc(alertIdx, pbs.centerHz, mpeg70Override = m70, mpeg71Override = m71)
                val locked = report.demod.locked
                StreamHolder.alertLocked = locked
                StreamHolder.isAlertTuning = false
                StreamHolder.alertRfLine = "${tunerName(alertIdx)}: ${report.rssiDbm} dBm · ${if (locked) "LOCKED" else "No Lock"} · SNR %.1f dB".format(report.demod.snrDb)
                updateSelectionUi()

                val pair = t.findBulkInEndpoint(alertIdx)
                if (pair == null) {
                    setStatus("Bulk IN EP not found for ${tunerName(alertIdx)}.")
                    return@thread
                }
                t.ensureClaimed(pair.first)
                StreamHolder.alertServer.start(
                    tuner = t,
                    tunerIndex = alertIdx,
                    epIn = pair.second,
                    conn = conn,
                    stationTitle = label,
                    onStatus = { msg -> if (StreamHolder.activeTab == "EAS") setStatus(msg) },
                    onStats = { s ->
                        val syncStr = if (s.syncLocked) "SYNC" else "NO SYNC"
                        StreamHolder.lastAlertStatsLine = "%.2f MB/s · %s · %s".format(s.mbPerSec, syncStr, s.readerMode)
                        if (StreamHolder.controlSecondary) {
                            StreamHolder.onStatsListener?.invoke(StreamHolder.lastAlertStatsLine)
                        }
                        if (activeWarnServer() === StreamHolder.alertServer) {
                            StreamHolder.onWarnListener?.invoke(StreamHolder.alertServer.getWarnStatus())
                        }
                    },
                    onSubchannels = { list ->
                        StreamHolder.alertSubchannels = list
                        if (StreamHolder.alertSelectedProgramNumber == null && list.isNotEmpty()) {
                            StreamHolder.alertSelectedProgramNumber = list.first().programNumber
                        }
                        StreamHolder.onSubchannelsListener?.invoke()
                        updateSelectionUi()
                    },
                    onEasAlert = { alert -> handleIncomingEasAlert(alert) },
                    onEpgBatch = { batch ->
                        val count = EpgStore.mergeEvents(applicationContext, batch)
                        StreamHolder.onEpgListener?.invoke(count)
                    },
                    onWarnUpdate = { st ->
                        if (activeWarnServer() === StreamHolder.alertServer) {
                            StreamHolder.onWarnListener?.invoke(st)
                        }
                    },
                    preferBulkTransfer = true,
                    pktSize = pktSz
                )
                val epHex = (pair.second.address and 0xFF).toString(16).uppercase()
                val r5f = try { "0x" + t.readReg(0x5F).toString(16).uppercase() } catch (_: Exception) { "?" }
                StreamHolder.lastAlertEpInfo = "EP 0x$epHex · R5F=$r5f · pkt=0x${pktSz.toString(16).uppercase()}"
                StreamHolder.alertServer.setWarnRecording(StreamHolder.warnRecordDesired)
                setStatus("Alert Radio active on ${tunerName(alertIdx)} · ${pbs.callsign} (port 8081)!")
            } catch (e: Exception) {
                StreamHolder.isAlertTuning = false
                StreamHolder.alertLocked = false
                StreamHolder.alertRfLine = "Alert Tuner error: ${e.message}"
                updateSelectionUi()
                setStatus("Alert Tuner T$alertIdx error: ${e.message}")
            }
        }
    }

    private fun countSyncRuns(buf: ByteArray, len: Int, syncByte: Int, stride: Int): Int {
        var best = 0
        var offset = 0
        val maxOff = minOf(stride, len)
        while (offset < maxOff) {
            var run = 0
            var idx = offset
            while (idx < len) {
                if ((buf[idx].toInt() and 0xFF) == syncByte) {
                    run++
                    if (run > best) best = run
                } else {
                    run = 0
                }
                idx += stride
            }
            offset++
        }
        return best
    }

    @Volatile private var cancelSolver = false

    private fun formatHex256(regs: IntArray): String {
        val sb = StringBuilder()
        for (row in 0..15) {
            sb.append((row * 16).toString(16).uppercase().padStart(2, '0')).append(":")
            for (col in 0..15) {
                val v = regs[row * 16 + col]
                sb.append(" ").append(if (v >= 0) v.toString(16).uppercase().padStart(2, '0') else "--")
            }
            sb.append("\n")
        }
        return sb.toString()
    }

    private fun findPeriod(buf: ByteArray, got: Int, maxP: Int = 32): Int {
        val checkLen = minOf(got, 64)
        if (checkLen < 8) return 0
        for (p in 1..maxP) {
            if (p * 2 > checkLen) break
            var match = true
            for (i in p until checkLen) {
                if (buf[i] != buf[i % p]) { match = false; break }
            }
            if (match) return p
        }
        return 0
    }

    private fun topBytesSummary(buf: ByteArray, got: Int): String {
        if (got <= 0) return ""
        val counts = IntArray(256)
        val n = minOf(got, 4096)
        for (i in 0 until n) counts[buf[i].toInt() and 0xFF]++
        return counts.indices
            .map { it to counts[it] }
            .filter { it.second > 0 }
            .sortedByDescending { it.second }
            .take(4)
            .joinToString(",") { (b, c) -> "%02X:%d%%".format(b, (c * 100) / n) }
    }

    private fun loadT1OverridesInto(t: DualHdTuner) {
        t.t1BridgeR5c = AppPrefs.getT1BridgeR5c(this)
        t.t1BridgeR5f = AppPrefs.getT1BridgeR5f(this)
        t.t1BridgeR50 = AppPrefs.getT1BridgeR50(this)
        t.t1BridgeR0d = AppPrefs.getT1BridgeR0d(this)
        t.t1CustomEm = AppPrefs.parseRegPairs(AppPrefs.getT1CustomEm(this))
        t.t1CustomLg = AppPrefs.parseRegPairs(AppPrefs.getT1CustomLg(this))
        t.t1UseAlt1 = AppPrefs.getT1UseAlt1(this)
    }

    private fun runT1Diagnostics() {
        val t = StreamHolder.tuner ?: run {
            setStatus("Connect WinTV-dualHD USB first.")
            return
        }
        val conn = StreamHolder.activeConn ?: return
        if (StreamHolder.isDiagRunning || StreamHolder.isAlertTuning || StreamHolder.isScanning) {
            setStatus("Secondary tuner is busy — wait a moment.")
            return
        }
        val alertIdx = StreamHolder.alertTunerIndex
        val primaryIdx = StreamHolder.selectedTuner
        val pbs = StreamHolder.stations.firstOrNull { it.callsign.equals("WKOP", ignoreCase = true) }
            ?: StreamHolder.stations.firstOrNull { it.callsign.equals("WETP", ignoreCase = true) }
            ?: StreamHolder.stations.firstOrNull { it.network.contains("PBS", ignoreCase = true) }
            ?: StreamHolder.stations.firstOrNull()
        if (pbs == null) {
            setStatus("Add at least one station first.")
            return
        }

        val wasAlertActive = StreamHolder.alertLocked || StreamHolder.alertLabel.isNotEmpty()
        val t0Busy = StreamHolder.activeLocked || StreamHolder.isTuning
        StreamHolder.isDiagRunning = true
        cancelSolver = false

        val progressTv = TextView(this).apply {
            text = "Starting T$alertIdx Auto-Diag v1.0.0 on ${pbs.callsign}…\n(Testing reset isolation, EP 0x84, GPIO, alt1, 5C×LG71)"
            textSize = 11.5f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.parseColor(theme.text))
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val progressDlg = AlertDialog.Builder(this)
            .setTitle("T$alertIdx Auto-Diag v1.0.0…")
            .setView(progressTv)
            .setCancelable(false)
            .setNegativeButton("Stop Early") { _, _ -> cancelSolver = true }
            .show()

        fun updateProg(msg: String) = runOnUiThread {
            if (progressDlg.isShowing) progressTv.text = msg
        }

        thread {
            val details = StringBuilder()
            val changes = ArrayList<String>()
            var winEmSpec = ""
            var winLgSpec = ""
            var winAlt1 = false
            var winLabel = ""
            var totalProbes = 0

            val origEm = IntArray(256) { -1 }
            val origLg = HashMap<Int, Int>()
            var alt0Iface: UsbInterface? = null
            var switchedAlt = false

            try {
                StreamHolder.alertServer.stop()
                if (!StreamHolder.fwReadyByTuner[alertIdx] && StreamHolder.fwBytes != null) {
                    updateProg("Flashing T$alertIdx Si2157 firmware…")
                    t.flashSi2157Firmware(alertIdx, StreamHolder.fwBytes!!) { d, tot ->
                        updateProg("Flashing T$alertIdx FW $d/$tot…")
                    }
                    StreamHolder.fwReadyByTuner[alertIdx] = true
                }
                val pair1 = t.findBulkInEndpoint(alertIdx)
                val pair0 = t.findBulkInEndpoint(primaryIdx)
                if (pair1 == null) {
                    setStatus("Bulk IN EP not found for T$alertIdx.")
                    return@thread
                }
                alt0Iface = t.findAltInterface(pair1.first.id, 0) ?: pair1.first
                val alt1Iface = t.findAltInterface(pair1.first.id, 1)
                t.ensureClaimed(pair1.first)

                t.t1CustomEm = emptyList()
                t.t1CustomLg = emptyList()
                t.t1BridgeR5c = -1; t.t1BridgeR5f = -1; t.t1BridgeR50 = -1; t.t1BridgeR0d = -1
                t.t1UseAlt1 = false

                updateProg("Tuning T$alertIdx to ${pbs.callsign} RF ${pbs.rfChannel}…")
                val rep1 = t.tuneAtsc(alertIdx, pbs.centerHz)
                val emSnap = t.readRegBlock256()
                for (i in 0..255) origEm[i] = emSnap[i]
                val lgRegsSave = intArrayOf(0x00, 0x01, 0x02, 0x03, 0x04, 0x05, 0x06, 0x08, 0x09, 0x10, 0x11, 0x70, 0x71, 0x72, 0x73, 0x74, 0x75, 0x76, 0x77)
                lgRegsSave.forEach { r -> origLg[r] = try { t.readDemodReg(alertIdx, r) } catch (_: Exception) { -1 } }
                val keepT0 = if (t0Busy && origEm[0x5F] >= 0) (origEm[0x5F] and 0x03) else 0x00

                val buf32 = ByteArray(32768)
                val buf4 = ByteArray(4096)
                val tmpBuf = ByteArray(16384)

                fun hexOf(buf: ByteArray, count: Int, total: Int): String {
                    val end = minOf(count, total)
                    return (0 until end).joinToString(" ") {
                        (buf[it].toInt() and 0xFF).toString(16).uppercase().padStart(2, '0')
                    }
                }

                fun fmt2(v: Int): String = if (v >= 0) v.toString(16).uppercase().padStart(2, '0') else "--"

                fun readBytes(ep: UsbEndpoint, dst: ByteArray, maxB: Int, flush: Int, waitMs: Long, pktTo: Int): Int {
                    repeat(flush) { conn.bulkTransfer(ep, tmpBuf, minOf(4096, tmpBuf.size), 25) }
                    var total = 0
                    val deadline = System.currentTimeMillis() + waitMs
                    while (total < maxB && System.currentTimeMillis() < deadline) {
                        val n = conn.bulkTransfer(ep, tmpBuf, minOf(tmpBuf.size, maxB - total), pktTo)
                        if (n > 0) {
                            System.arraycopy(tmpBuf, 0, dst, total, n)
                            total += n
                        } else {
                            break
                        }
                    }
                    return total
                }

                fun clearHalt(epAddr: Int): Int =
                    try { conn.controlTransfer(0x02, 0x01, 0, epAddr and 0xFF, null, 0, 300) } catch (_: Exception) { -99 }

                fun restoreBridgeBase() {
                    if (origEm[0x0D] >= 0) t.writeReg(0x0D, origEm[0x0D])
                    if (origEm[0x50] >= 0) t.writeReg(0x50, origEm[0x50])
                    if (origEm[0x5C] >= 0) t.writeReg(0x5C, origEm[0x5C])
                    t.writeReg(0x5D, if (origEm[0x5D] >= 0) origEm[0x5D] else 0x40)
                    t.writeReg(0x5E, 0x40)
                    t.writeReg(0x5F, 0x10 or keepT0)
                }

                fun restoreLgBase() {
                    for ((r, v) in origLg) {
                        if (v >= 0) try { t.writeDemodReg(alertIdx, r, v) } catch (_: Exception) {}
                    }
                }

                fun recordProbe(label: String, ep: UsbEndpoint, waitMs: Long, emSpec: String, lgSpec: String, useAlt1: Boolean, alwaysLog: Boolean = false): String {
                    totalProbes++
                    val got = readBytes(ep, buf32, 32768, 2, waitMs, 60)
                    val r47 = if (got >= 188) countSyncRuns(buf32, got, 0x47, 188) else 0
                    val rB8 = if (got >= 188) countSyncRuns(buf32, got, 0xB8, 188) else 0
                    val rE2 = if (got >= 188) countSyncRuns(buf32, got, 0xE2, 188) else 0
                    val r74 = if (got >= 188) countSyncRuns(buf32, got, 0x74, 188) else 0
                    val per = findPeriod(buf32, got)
                    val line = "$label -> ${got}B r47=$r47 rB8=$rB8 rE2=$rE2 r74=$r74 per=$per [${topBytesSummary(buf32, got)}] | ${hexOf(buf32, 16, got)}"
                    if (alwaysLog) details.append(line).append("\n")
                    if (r47 >= 20 && winLabel.isEmpty() && ep.address == pair1.second.address) {
                        winEmSpec = emSpec; winLgSpec = lgSpec; winAlt1 = useAlt1; winLabel = label
                        changes.add(0, ">>> WIN! $line")
                    }
                    return line
                }

                // BASELINE
                restoreBridgeBase()
                Thread.sleep(25)
                val baseGot = readBytes(pair1.second, buf32, 32768, 2, 400L, 60)
                val baseSig = if (baseGot >= 4) hexOf(buf32, 4, baseGot) else ""
                val baseRun = if (baseGot >= 188) countSyncRuns(buf32, baseGot, 0x47, 188) else 0
                val basePer = findPeriod(buf32, baseGot)
                details.append("Station: ${pbs.virtualMajor} ${pbs.callsign} RF ${pbs.rfChannel} (${pbs.centerMHz} MHz) | t0Busy=$t0Busy\n")
                details.append("T$alertIdx RF: ${rep1.rssiDbm} dBm · ${if (rep1.demod.locked) "LOCKED" else "NO LOCK"} · SNR %.1f dB · R80=%02X RA6=%02X\n".format(rep1.demod.snrDb, rep1.demod.reg80, rep1.demod.regA6))
                details.append("BASE(EP=0x%02X): %dB r47=%d per=%d [%s] | %s\n\n".format(
                    pair1.second.address and 0xFF, baseGot, baseRun, basePer, topBytesSummary(buf32, baseGot), hexOf(buf32, 16, baseGot)
                ))

                // [A] 5F=00 sanity + Soft-reset isolation (0x0000=0x7F held LOW!)
                updateProg("[A/6] Soft-reset isolation (00=7F)…")
                details.append("[A] Reset & Gate Isolation\n")
                t.writeReg(0x5F, keepT0)
                Thread.sleep(20)
                recordProbe("5F=00 EP85", pair1.second, 250L, "", "", false, alwaysLog = true)

                restoreBridgeBase()
                val lg00Orig = origLg[0x00] ?: 0xFF
                try { t.writeDemodReg(alertIdx, 0x0000, lg00Orig and 0x7F) } catch (_: Exception) {}
                val lg00ReadLow = try { t.readDemodReg(alertIdx, 0x0000) } catch (_: Exception) { -1 }
                Thread.sleep(100)
                val rstLine = recordProbe("LG[00]=7F(read=${fmt2(lg00ReadLow)}) HELD LOW", pair1.second, 300L, "", "", false, alwaysLog = true)
                if (!rstLine.contains("-> 0B") && rstLine.contains(baseSig) && baseSig.isNotEmpty()) {
                    changes.add("!! ISOLATION: Even with T$alertIdx LG[00]=7F (reset LOW), EP85 STILL returned $baseSig -> stuck inside EM28174 bridge!")
                } else {
                    changes.add(" * ISOLATION: LG[00]=7F changed EP85 -> $rstLine")
                }
                try { t.writeDemodReg(alertIdx, 0x0000, lg00Orig or 0x80) } catch (_: Exception) {}
                Thread.sleep(250)
                recordProbe("LG[00]=FF RELEASED", pair1.second, 350L, "", "", false, alwaysLog = true)

                // [B] Write-readback & parallel 71=BD/7D/FD WITH soft-reset + wait for RF relock
                updateProg("[B/6] LG[71] write-readback + reset…")
                details.append("\n[B] LG[71] Parallel/Bit-SOP + Soft-Reset\n")
                for (l71 in intArrayOf(0xBD, 0x7D, 0xFD, 0x80, 0x00, 0x3D)) {
                    if (cancelSolver || winLabel.isNotEmpty()) break
                    try {
                        t.writeDemodReg(alertIdx, 0x0071, l71)
                        val rb71 = t.readDemodReg(alertIdx, 0x0071)
                        val rb70 = t.readDemodReg(alertIdx, 0x0070)
                        t.writeDemodReg(alertIdx, 0x0000, lg00Orig and 0x7F)
                        Thread.sleep(30)
                        t.writeDemodReg(alertIdx, 0x0000, lg00Orig or 0x80)
                        // Wait up to 900ms for demod lock after reset
                        var locked = false
                        val dl = System.currentTimeMillis() + 900L
                        while (System.currentTimeMillis() < dl) {
                            if (t.readDemodStatus(alertIdx).locked) { locked = true; break }
                            Thread.sleep(80)
                        }
                        val ln = recordProbe("LG71=%02X(rb=%02X,70=%02X,lock=%s)".format(l71, rb71, rb70, locked), pair1.second, 320L, "5F=10,5C=01,5E=40", "71=%02X".format(l71), false, alwaysLog = true)
                        if (baseSig.isNotEmpty() && !ln.endsWith(baseSig) && !ln.contains("-> 0B") && !ln.contains(baseSig)) {
                            changes.add(" * $ln")
                        }
                    } catch (e: Exception) {
                        details.append("LG71=%02X ERR: ${e.message}\n".format(l71))
                    }
                }
                restoreLgBase()

                // [C] T1-only (5F=10) on EP 0x84 & EP 0x85
                if (!cancelSolver && winLabel.isEmpty()) {
                    updateProg("[C/6] Testing T1-only on EP 0x84…")
                    details.append("\n[C] Endpoint Routing (T1-only 5F=10)\n")
                    restoreBridgeBase()
                    t.writeReg(0x5F, 0x10)
                    Thread.sleep(25)
                    if (pair0 != null) {
                        val ln84 = recordProbe("5F=10 EP84", pair0.second, 300L, "", "", false, alwaysLog = true)
                        if (!ln84.contains("-> 0B")) changes.add("!! EP84 got data while ONLY 5F=10! $ln84")
                    }
                    recordProbe("5F=10 EP85", pair1.second, 300L, "5F=10", "", false, alwaysLog = true)
                    restoreBridgeBase()
                }

                // [D] Exact working T0 GPIO + packet size state all at once
                if (!cancelSolver && winLabel.isEmpty()) {
                    updateProg("[D/6] Testing T0 GPIO state all at once…")
                    details.append("\n[D] Working T0 GPIO + Transport State\n")
                    t.writeReg(0x80, 0xF5)
                    t.writeReg(0x85, 0x88)
                    t.writeReg(0x86, 0x05)
                    t.writeReg(0x5D, 0x40)
                    t.writeReg(0x5E, 0x40)
                    t.writeReg(0x5C, 0x01)
                    t.writeReg(0x5F, 0x10 or keepT0)
                    Thread.sleep(30)
                    val lnGpio = recordProbe("GPIO(80=F5,85=88,86=05,5D=40)", pair1.second, 320L, "80=F5,85=88,86=05,5D=40,5E=40,5C=01,5F=10", "", false, alwaysLog = true)
                    if (baseSig.isNotEmpty() && !lnGpio.contains(baseSig)) changes.add(" * $lnGpio")
                    // Restore GPIO
                    for (r in intArrayOf(0x80, 0x85, 0x86)) if (origEm[r] >= 0) t.writeReg(r, origEm[r])
                    restoreBridgeBase()
                }

                // [E] IF0 alt1 + CLEAR_HALT + 5D=40/5E=40/5F=10
                if (!cancelSolver && winLabel.isEmpty() && alt1Iface != null) {
                    updateProg("[E/6] Testing IF0 alt1 + CLEAR_HALT…")
                    details.append("\n[E] IF0 alt1 + CLEAR_HALT\n")
                    val rc85 = clearHalt(pair1.second.address)
                    val okAlt = try { conn.setInterface(alt1Iface) } catch (_: Exception) { false }
                    switchedAlt = okAlt
                    t.writeReg(0x5D, 0x40); t.writeReg(0x5E, 0x40); t.writeReg(0x5C, 0x01); t.writeReg(0x5F, 0x10 or keepT0)
                    Thread.sleep(25)
                    val lnAlt = recordProbe("alt1(ok=$okAlt,ch=$rc85,5D=40)", pair1.second, 320L, "5D=40,5E=40,5C=01,5F=10", "", true, alwaysLog = true)
                    if (baseSig.isNotEmpty() && !lnAlt.contains(baseSig)) changes.add(" * $lnAlt")
                    try { conn.setInterface(alt0Iface) } catch (_: Exception) {}
                    switchedAlt = false
                    restoreBridgeBase()
                }

                // [F] 5C x LG[71] matrix + 5C remaining 0x40..0xFF
                if (!cancelSolver && winLabel.isEmpty()) {
                    updateProg("[F/6] Testing 5C × LG[71] matrix…")
                    details.append("\n[F] 5C × LG[71] Combo Matrix (changes only)\n")
                    val cList = intArrayOf(0x00, 0x01, 0x02, 0x04, 0x05, 0x08, 0x10, 0x11, 0x20, 0x40, 0x80, 0x81)
                    val lList = intArrayOf(0x3D, 0xBD, 0x7D, 0xFD)
                    var comboChanges = 0
                    for (l71 in lList) {
                        if (cancelSolver || winLabel.isNotEmpty()) break
                        try { t.writeDemodReg(alertIdx, 0x0071, l71) } catch (_: Exception) { continue }
                        for (c in cList) {
                            if (cancelSolver || winLabel.isNotEmpty()) break
                            totalProbes++
                            t.writeReg(0x5F, keepT0)
                            t.writeReg(0x5C, c)
                            t.writeReg(0x5E, 0x40)
                            t.writeReg(0x5F, 0x10 or keepT0)
                            Thread.sleep(6)
                            val got = readBytes(pair1.second, buf4, 4096, 1, 70L, 30)
                            if (got > 0) {
                                val sig = hexOf(buf4, 4, got)
                                val r47 = if (got >= 188) countSyncRuns(buf4, got, 0x47, 188) else 0
                                if (r47 >= 8 || (baseSig.isNotEmpty() && sig != baseSig)) {
                                    val ln = recordProbe("5C=%02X LG71=%02X".format(c, l71), pair1.second, 280L, "5C=%02X,5E=40,5F=10".format(c), "71=%02X".format(l71), false, alwaysLog = true)
                                    changes.add(" * $ln")
                                    comboChanges++
                                }
                            }
                        }
                    }
                    if (comboChanges == 0) details.append("(all 48 combos were 0B or identical to BASE)\n")
                    restoreLgBase()
                    restoreBridgeBase()

                    // Sweep remaining 5C 0x40..0xFF
                    var c5cChanges = 0
                    for (c in 0x40..0xFF) {
                        if (cancelSolver || winLabel.isNotEmpty()) break
                        if (c % 32 == 0) updateProg("[F/6] EM28xx 0x5C (%02X/FF)…".format(c))
                        totalProbes++
                        t.writeReg(0x5F, keepT0)
                        t.writeReg(0x5C, c)
                        t.writeReg(0x5F, 0x10 or keepT0)
                        Thread.sleep(4)
                        val got = readBytes(pair1.second, buf4, 4096, 1, 55L, 25)
                        if (got > 0) {
                            val sig = hexOf(buf4, 4, got)
                            val r47 = if (got >= 188) countSyncRuns(buf4, got, 0x47, 188) else 0
                            if (r47 >= 8 || (baseSig.isNotEmpty() && sig != baseSig)) {
                                val ln = recordProbe("5C=%02X".format(c), pair1.second, 260L, "5C=%02X,5E=40,5F=10".format(c), "", false, alwaysLog = true)
                                changes.add(" * $ln")
                                c5cChanges++
                            }
                        }
                    }
                    if (c5cChanges == 0) details.append("(5C 40..FF: all 0B or identical to BASE)\n")
                    restoreBridgeBase()
                }

                // Snapshot EM28xx 0x00..0xFF & LGDT3306A key regs
                val emNow = t.readRegBlock256()
                details.append("\nEM28xx 0x00..0xFF (baseline):\n").append(formatHex256(origEm))
                details.append("EM28xx 0x80..0x87 (now): ")
                for (r in 0x80..0x87) details.append("%02X=%s ".format(r, fmt2(emNow[r])))
                details.append("\nT$alertIdx LG 0x70..0x77: ")
                for (r in 0x70..0x77) details.append("%02X=%s ".format(r, fmt2(try { t.readDemodReg(alertIdx, r) } catch (_: Exception) { -1 })))
                details.append("\n")

                if (winLabel.isNotEmpty()) {
                    AppPrefs.setT1CustomOverrides(applicationContext, winEmSpec, winLgSpec, winAlt1)
                    loadT1OverridesInto(t)
                }
            } catch (e: Exception) {
                details.append("\nERROR: ${e.message}\n")
            } finally {
                if (winLabel.isEmpty()) {
                    if (switchedAlt && alt0Iface != null) {
                        try { conn.setInterface(alt0Iface) } catch (_: Exception) {}
                    }
                    for ((r, v) in origLg) {
                        if (v >= 0) try { t.writeDemodReg(alertIdx, r, v) } catch (_: Exception) {}
                    }
                    for (r in intArrayOf(0x0D, 0x50, 0x5C, 0x5D, 0x5E, 0x80, 0x85, 0x86)) {
                        if (origEm[r] >= 0) try { t.writeReg(r, origEm[r]) } catch (_: Exception) {}
                    }
                    if (origEm[0x5F] >= 0) {
                        try { t.writeReg(0x5F, if (wasAlertActive) (origEm[0x5F] or 0x10) else origEm[0x5F]) } catch (_: Exception) {}
                    }
                }
                StreamHolder.isDiagRunning = false
            }

            val topBlock = StringBuilder()
            topBlock.append("DualHD Live v1.0.0 — T$alertIdx Auto-Diag\n")
            if (winLabel.isNotEmpty()) {
                topBlock.append(">>> FOUND & AUTO-SAVED FIX: $winLabel <<<\n")
                topBlock.append("Saved EM=[$winEmSpec] LG=[$winLgSpec] alt1=$winAlt1\n\n")
            } else {
                topBlock.append("Probes: $totalProbes | Cancelled: $cancelSolver\n\n")
            }
            topBlock.append("KEY FINDINGS / CHANGES (${changes.size}):\n")
            if (changes.isEmpty()) {
                topBlock.append("(none differed from BASE)\n")
            } else {
                changes.take(40).forEach { topBlock.append(it).append("\n") }
            }
            topBlock.append("\n").append(details.toString())
            val finalReport = topBlock.toString()

            runOnUiThread {
                if (progressDlg.isShowing) progressDlg.dismiss()
                setStatus(if (winLabel.isNotEmpty()) "T$alertIdx FIX SAVED: $winLabel!" else "Auto-Diag v1.0.0 done — tap Copy Report.")
                val tv = TextView(this).apply {
                    text = finalReport
                    textSize = 9.5f
                    typeface = Typeface.MONOSPACE
                    setTextColor(Color.parseColor(theme.text))
                    setTextIsSelectable(true)
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                }
                val hsv = HorizontalScrollView(this).apply { addView(tv) }
                val sv = ScrollView(this).apply { addView(hsv) }
                AlertDialog.Builder(this)
                    .setTitle(if (winLabel.isNotEmpty()) "T$alertIdx Fixed & Saved!" else "Auto-Diag v1.0.0 Report")
                    .setView(sv)
                    .setPositiveButton(if (winLabel.isNotEmpty()) "Start T$alertIdx PBS" else "Close") { _, _ ->
                        if (winLabel.isNotEmpty()) tuneBestPbsStation(manual = true)
                    }
                    .setNegativeButton("Paste Script") { _, _ -> showT1RegisterLab() }
                    .setNeutralButton("Copy Report") { _, _ ->
                        val cb = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cb.setPrimaryClip(ClipData.newPlainText("DualHD v1.0.0 Diag", finalReport))
                        setStatus("Copied v1.0.0 diag report!")
                    }
                    .show()
            }
        }
    }

    private fun decodeScriptInput(raw: String): String {
        val trimmed = raw.trim()
        return if (trimmed.startsWith("B64:", ignoreCase = true)) {
            val payload = trimmed.substring(4).replace("\\s+".toRegex(), "")
            String(Base64.decode(payload, Base64.DEFAULT), Charsets.UTF_8)
        } else {
            trimmed
        }
    }

    private fun showT1RegisterLab() {
        val t = StreamHolder.tuner ?: run {
            setStatus("Connect WinTV-dualHD USB first.")
            return
        }
        val conn = StreamHolder.activeConn ?: return
        val alertIdx = StreamHolder.alertTunerIndex
        val primaryIdx = StreamHolder.selectedTuner

        val preset = """
            # Paste plain commands OR B64:... in this single box!
            EM 5F=10, 5C=01, 5E=40
            READ 85 32 2
            EMR 5C-5F
            EMR 80-87
            LGR 70-77
        """.trimIndent()

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(6))
        }
        val hintTv = TextView(this).apply {
            text = "Paste 1 command block (or B64:...) — supports EM, EMR, LG, LGR, CTRL, ALT, CHALT, SLEEP, TUNE, READ, DUMP, SAVE_EM, SAVE_LG, SAVE_ALT1, CLEAR_FIX."
            textSize = 10.5f
            setTextColor(Color.parseColor(theme.muted))
        }
        val scriptInput = EditText(this).apply {
            setText(preset)
            hint = "Paste commands or B64:..."
            minLines = 5
            maxLines = 9
            gravity = Gravity.TOP or Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            textSize = 10.5f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.parseColor(theme.text))
            background = cardDrawable(theme.bg, theme.border, 8)
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        val outView = TextView(this).apply {
            text = "Tap Paste then Run Script. Output appears here (selectable + Copy button)."
            textSize = 9.5f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.parseColor(theme.text))
            setTextIsSelectable(true)
            background = cardDrawable(theme.bg, theme.border, 8)
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }

        var lastOutput = ""
        val row1 = row()
        val pasteBtn = makeButton("Paste", theme.cardAlt, theme.text, bordered = true) {
            val cb = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = cb.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString()?.trim()
            if (!clip.isNullOrEmpty()) {
                scriptInput.setText(clip)
                outView.text = "Pasted ${clip.length} chars. Tap Run Script!"
            } else {
                outView.text = "Clipboard is empty."
            }
        }
        val copyBtn = makeButton("Copy Out", theme.cardAlt, theme.text, bordered = true) {
            if (lastOutput.isNotEmpty()) {
                val cb = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cb.setPrimaryClip(ClipData.newPlainText("DualHD Script Output", lastOutput))
                setStatus("Copied script output!")
            }
        }
        val runBtn = makeButton("Run Script", theme.accent, theme.onAccent) {
            val rawText = scriptInput.text.toString()
            outView.text = "Running script…"
            StreamHolder.isDiagRunning = true
            thread {
                val sb = StringBuilder()
                sb.append("DualHD Live v1.0.0 — Script Output\n")
                try {
                    StreamHolder.alertServer.stop()
                    val decoded = decodeScriptInput(rawText)
                    val cmds = decoded.split("\n", ";")
                        .map { it.trim() }
                        .filter { it.isNotEmpty() && !it.startsWith("#") }
                    if (cmds.isEmpty()) {
                        sb.append("(no commands found)\n")
                    }
                    fun hexBytes(b: ByteArray, n: Int): String = (0 until minOf(n, b.size)).joinToString(" ") {
                        (b[it].toInt() and 0xFF).toString(16).uppercase().padStart(2, '0')
                    }
                    fun parseHex(s: String): Int? = s.trim().removePrefix("0x").removePrefix("0X").toIntOrNull(16)
                    for (line in cmds) {
                        val parts = line.split(Regex("\\s+"), limit = 2)
                        val op = parts[0].uppercase(Locale.US)
                        val arg = if (parts.size > 1) parts[1].trim() else ""
                        try {
                            when (op) {
                                "EM" -> {
                                    val pairs = AppPrefs.parseRegPairs(arg)
                                    pairs.forEach { (r, v) -> t.writeReg(r, v) }
                                    sb.append("EM OK: ").append(pairs.joinToString(",") { "%02X=%02X".format(it.first, it.second) }).append("\n")
                                }
                                "EMR" -> {
                                    val rng = if (arg.contains("-")) arg.split("-", limit = 2) else listOf(arg, arg)
                                    val s = parseHex(rng[0]) ?: 0
                                    val e = parseHex(rng[1]) ?: s
                                    sb.append("EMR:")
                                    for (r in s.coerceIn(0, 255)..e.coerceIn(0, 255)) {
                                        val v = t.readReg(r)
                                        sb.append(" %02X=%02X".format(r, v))
                                    }
                                    sb.append("\n")
                                }
                                "LG", "LG1", "LG0" -> {
                                    val ti = if (op == "LG0") primaryIdx else alertIdx
                                    val pairs = AppPrefs.parseRegPairs(arg)
                                    pairs.forEach { (r, v) -> t.writeDemodReg(ti, r, v) }
                                    sb.append("$op OK: ").append(pairs.joinToString(",") { "%02X=%02X".format(it.first, it.second) }).append("\n")
                                }
                                "LGR", "LG1R", "LG0R" -> {
                                    val ti = if (op == "LG0R") primaryIdx else alertIdx
                                    val rng = if (arg.contains("-")) arg.split("-", limit = 2) else listOf(arg, arg)
                                    val s = parseHex(rng[0]) ?: 0
                                    val e = parseHex(rng[1]) ?: s
                                    sb.append("$op:")
                                    for (r in s.coerceIn(0, 255)..e.coerceIn(0, 255)) {
                                        val v = t.readDemodReg(ti, r)
                                        sb.append(" %02X=%02X".format(r, v))
                                    }
                                    sb.append("\n")
                                }
                                "CTRL" -> {
                                    val tok = arg.split(Regex("\\s+")).filter { it.isNotEmpty() }
                                    val bm = parseHex(tok.getOrElse(0) { "C0" }) ?: 0xC0
                                    val br = parseHex(tok.getOrElse(1) { "00" }) ?: 0
                                    val wv = parseHex(tok.getOrElse(2) { "00" }) ?: 0
                                    val wi = parseHex(tok.getOrElse(3) { "00" }) ?: 0
                                    val dStr = tok.getOrElse(4) { "1" }
                                    if ((bm and 0x80) != 0) {
                                        val len = dStr.toIntOrNull()?.coerceIn(1, 256) ?: 1
                                        val b = ByteArray(len)
                                        val rc = conn.controlTransfer(bm, br, wv, wi, b, len, 500)
                                        sb.append("CTRL IN rc=$rc: ${if (rc > 0) hexBytes(b, rc) else ""}\n")
                                    } else {
                                        val clean = dStr.replace(",", "").replace(":", "")
                                        val b = if (clean.length >= 2 && clean.length % 2 == 0) {
                                            ByteArray(clean.length / 2) { clean.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
                                        } else ByteArray(0)
                                        val rc = conn.controlTransfer(bm, br, wv, wi, b, b.size, 500)
                                        sb.append("CTRL OUT rc=$rc (${hexBytes(b, b.size)})\n")
                                    }
                                }
                                "ALT" -> {
                                    val alt = if (arg.trim() == "1") 1 else 0
                                    val pair = t.findBulkInEndpoint(alertIdx)
                                    val ok = if (pair != null) {
                                        t.ensureClaimed(pair.first)
                                        t.setInterfaceAlt(pair.first.id, alt)
                                    } else false
                                    sb.append("ALT $alt -> ok=$ok\n")
                                }
                                "CHALT" -> {
                                    val ep = parseHex(arg.ifBlank { "85" }) ?: 0x85
                                    val rc = conn.controlTransfer(0x02, 0x01, 0, ep and 0xFF, null, 0, 300)
                                    sb.append("CHALT 0x%02X -> rc=%d\n".format(ep, rc))
                                }
                                "SLEEP" -> {
                                    val ms = arg.toLongOrNull()?.coerceIn(1L, 5000L) ?: 20L
                                    Thread.sleep(ms)
                                    sb.append("SLEEP ${ms}ms\n")
                                }
                                "TUNE", "TUNE0" -> {
                                    val ti = if (op == "TUNE0") primaryIdx else alertIdx
                                    val st = KnoxvilleStations.lookup(arg.ifBlank { "WKOP" }, StreamHolder.stations)
                                    if (st != null) {
                                        if (!StreamHolder.fwReadyByTuner[ti] && StreamHolder.fwBytes != null) {
                                            t.flashSi2157Firmware(ti, StreamHolder.fwBytes!!) { _, _ -> }
                                            StreamHolder.fwReadyByTuner[ti] = true
                                        }
                                        val rep = t.tuneAtsc(ti, st.centerHz)
                                        sb.append("TUNE T$ti ${st.callsign} RF${st.rfChannel}: ${rep.rssiDbm}dBm lock=${rep.demod.locked} snr=%.1f R80=%02X RA6=%02X\n".format(rep.demod.snrDb, rep.demod.reg80, rep.demod.regA6))
                                    } else {
                                        sb.append("TUNE: station not found ($arg)\n")
                                    }
                                }
                                "READ" -> {
                                    val tok = arg.split(Regex("\\s+")).filter { it.isNotEmpty() }
                                    val epNum = parseHex(tok.getOrElse(0) { "85" }) ?: 0x85
                                    val kb = tok.getOrElse(1) { "32" }.toIntOrNull()?.coerceIn(4, 128) ?: 32
                                    val flush = tok.getOrElse(2) { "2" }.toIntOrNull()?.coerceIn(0, 8) ?: 2
                                    val targetIdx = if (epNum == 0x84) primaryIdx else alertIdx
                                    val epPair = t.findBulkInEndpoint(targetIdx)
                                    if (epPair == null) {
                                        sb.append("READ: EP 0x%02X not found\n".format(epNum))
                                    } else {
                                        t.ensureClaimed(epPair.first)
                                        val tmp = ByteArray(16384)
                                        val dst = ByteArray(kb * 1024)
                                        repeat(flush) { conn.bulkTransfer(epPair.second, tmp, tmp.size, 60) }
                                        var got = 0
                                        val dl = System.currentTimeMillis() + 500L
                                        while (got < dst.size && System.currentTimeMillis() < dl) {
                                            val n = conn.bulkTransfer(epPair.second, tmp, minOf(tmp.size, dst.size - got), 100)
                                            if (n > 0) {
                                                System.arraycopy(tmp, 0, dst, got, n)
                                                got += n
                                            } else break
                                        }
                                        val r47 = if (got >= 188) countSyncRuns(dst, got, 0x47, 188) else 0
                                        val rB8 = if (got >= 188) countSyncRuns(dst, got, 0xB8, 188) else 0
                                        val rE2 = if (got >= 188) countSyncRuns(dst, got, 0xE2, 188) else 0
                                        val per = findPeriod(dst, got)
                                        sb.append("READ 0x%02X -> %dB r47=%d rB8=%d rE2=%d per=%d [%s] | %s\n".format(
                                            epPair.second.address and 0xFF, got, r47, rB8, rE2, per,
                                            topBytesSummary(dst, got), hexBytes(dst, minOf(24, got))
                                        ))
                                    }
                                }
                                "DUMP" -> {
                                    sb.append(t.dumpDiagSnapshot()).append("\n")
                                }
                                "SAVE_EM" -> {
                                    AppPrefs.setT1CustomOverrides(applicationContext, arg, AppPrefs.getT1CustomLg(applicationContext), AppPrefs.getT1UseAlt1(applicationContext))
                                    loadT1OverridesInto(t)
                                    sb.append("SAVE_EM OK: $arg\n")
                                }
                                "SAVE_LG" -> {
                                    AppPrefs.setT1CustomOverrides(applicationContext, AppPrefs.getT1CustomEm(applicationContext), arg, AppPrefs.getT1UseAlt1(applicationContext))
                                    loadT1OverridesInto(t)
                                    sb.append("SAVE_LG OK: $arg\n")
                                }
                                "SAVE_ALT1" -> {
                                    val a1 = arg.trim() == "1"
                                    AppPrefs.setT1CustomOverrides(applicationContext, AppPrefs.getT1CustomEm(applicationContext), AppPrefs.getT1CustomLg(applicationContext), a1)
                                    loadT1OverridesInto(t)
                                    sb.append("SAVE_ALT1 OK: $a1\n")
                                }
                                "CLEAR_FIX" -> {
                                    AppPrefs.clearT1CustomOverrides(applicationContext)
                                    loadT1OverridesInto(t)
                                    sb.append("CLEAR_FIX OK\n")
                                }
                                else -> sb.append("UNKNOWN OP: $line\n")
                            }
                        } catch (e: Exception) {
                            sb.append("ERR [$line]: ${e.message}\n")
                        }
                    }
                } catch (e: Exception) {
                    sb.append("SCRIPT ERR: ${e.message}\n")
                } finally {
                    StreamHolder.isDiagRunning = false
                }
                val finalOut = sb.toString()
                lastOutput = finalOut
                runOnUiThread { outView.text = finalOut }
            }
        }
        row1.addView(pasteBtn, weight1())
        row1.addView(copyBtn, weight1())
        row1.addView(runBtn, weight1())

        val outHsv = HorizontalScrollView(this).apply { addView(outView) }
        box.addView(hintTv)
        box.addView(space(4))
        box.addView(scriptInput)
        box.addView(space(6))
        box.addView(row1)
        box.addView(space(6))
        box.addView(outHsv)

        val sv = ScrollView(this).apply { addView(box) }
        AlertDialog.Builder(this)
            .setTitle("Paste Script Runner (v1.0.0)")
            .setView(sv)
            .setPositiveButton("Close", null)
            .setNeutralButton("Clear Fix") { _, _ ->
                AppPrefs.clearT1CustomOverrides(applicationContext)
                loadT1OverridesInto(t)
                setStatus("Cleared all custom T$alertIdx overrides.")
            }
            .show()
    }

    private fun renderAlertMapAndList() {
        val allAlerts = WarnAlertStore.loadAll(this)
        val showTests = AppPrefs.getShowTestsOnMap(this)
        val realCount = allAlerts.count { it.isRealAlert }
        val testCount = allAlerts.size - realCount
        val mappedCount = allAlerts.count { it.lat != null && it.lon != null && (it.isRealAlert || showTests) }

        if (::mapSummaryView.isInitialized) {
            mapSummaryView.text = "USA Map · $mappedCount pinned ($realCount real · $testCount test)"
        }
        if (::usAlertMapView.isInitialized) {
            usAlertMapView.setAlerts(allAlerts, showTests, StreamHolder.selectedAlertKey)
        }
        if (::alertFilterAllBtn.isInitialized && ::alertFilterRealBtn.isInitialized) {
            val realOnly = StreamHolder.alertsRealOnly
            alertFilterAllBtn.background = cardDrawable(if (!realOnly) theme.accent else theme.cardAlt, if (!realOnly) theme.accent else theme.border, 8)
            alertFilterAllBtn.setTextColor(Color.parseColor(if (!realOnly) theme.onAccent else theme.text))
            alertFilterRealBtn.background = cardDrawable(if (realOnly) theme.accent else theme.cardAlt, if (realOnly) theme.accent else theme.border, 8)
            alertFilterRealBtn.setTextColor(Color.parseColor(if (realOnly) theme.onAccent else theme.text))
        }
        if (::pinQuickLookCard.isInitialized) {
            val sel = allAlerts.firstOrNull { it.dedupeKey.ifEmpty { it.eventId.toString() } == StreamHolder.selectedAlertKey }
            if (sel != null) renderPinQuickLook(sel) else pinQuickLookCard.visibility = View.GONE
        }
        if (!::alertCardsContainer.isInitialized) return
        alertCardsContainer.removeAllViews()

        val filtered = if (StreamHolder.alertsRealOnly) allAlerts.filter { it.isRealAlert } else allAlerts
        if (filtered.isEmpty()) {
            alertCardsContainer.addView(TextView(this).apply {
                text = if (StreamHolder.alertsRealOnly) {
                    "No real alerts received yet. System / Link Tests are hidden by the Real filter."
                } else {
                    "No decoded CMAC 2.0 / CAP / EAS alerts yet. Leave Alert Radio tuned to a PBS station to listen nationwide."
                }
                textSize = 11.5f
                setTextColor(Color.parseColor(theme.muted))
            })
            return
        }

        val tf = SimpleDateFormat("MMM d, h:mm a", Locale.US)
        filtered.forEach { a ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = cardDrawable(
                    if (a.isRealAlert) theme.errBg else theme.bg,
                    if (a.isRealAlert) theme.err else theme.border,
                    10
                )
                setPadding(dp(10), dp(8), dp(10), dp(8))
                setOnClickListener {
                    StreamHolder.selectedAlertKey = a.dedupeKey.ifEmpty { a.eventId.toString() }
                    if (::usAlertMapView.isInitialized && a.lat != null && a.lon != null) {
                        usAlertMapView.setAlerts(allAlerts, showTests, StreamHolder.selectedAlertKey)
                        renderPinQuickLook(a)
                    }
                    showAlertDetailDialog(a)
                }
            }
            val badge = if (a.isRealAlert) "🚨 ${a.eventCode.ifEmpty { "ALERT" }}" else "ℹ ${a.eventCode.ifEmpty { "TEST" }}"
            val hdr = row()
            hdr.addView(TextView(this).apply {
                text = "$badge · ${a.source}"
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.parseColor(if (a.isRealAlert) theme.errText else theme.text))
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            hdr.addView(TextView(this).apply {
                text = tf.format(Date(a.timestampMs))
                textSize = 10.5f
                setTextColor(Color.parseColor(theme.muted))
            })
            card.addView(hdr)

            val metaParts = ArrayList<String>()
            if (a.area.isNotBlank()) metaParts.add("Area: ${a.area}")
            else metaParts.add(if (a.lat != null) "Area: mapped" else "Area: unspecified")
            if (a.severity.isNotBlank()) metaParts.add(a.severity)
            if (a.durationLabel.isNotBlank()) metaParts.add("Length: ${a.durationLabel}")
            card.addView(TextView(this).apply {
                text = metaParts.joinToString(" · ")
                textSize = 11f
                setTextColor(Color.parseColor(theme.text))
            })

            if (a.text.isNotBlank()) {
                card.addView(space(2))
                card.addView(TextView(this).apply {
                    text = a.text.take(180)
                    textSize = 11f
                    setTextColor(Color.parseColor(theme.muted))
                })
            }

            val foot = ArrayList<String>()
            if (a.urls.isNotEmpty()) foot.add("🔗 ${a.urls.size} URL${if (a.urls.size == 1) "" else "s"}")
            if (a.allFields.isNotEmpty()) foot.add("${a.allFields.size} fields")
            foot.add("Tap for full details")
            card.addView(space(2))
            card.addView(TextView(this).apply {
                text = foot.joinToString(" · ")
                textSize = 10.5f
                setTextColor(Color.parseColor(theme.accent))
            })

            alertCardsContainer.addView(card)
            alertCardsContainer.addView(space(8))
        }
    }

    private fun renderPinQuickLook(a: EasAlert) {
        if (!::pinQuickLookCard.isInitialized) return
        pinQuickLookCard.removeAllViews()
        pinQuickLookCard.visibility = View.VISIBLE
        pinQuickLookCard.addView(TextView(this).apply {
            val tag = if (a.isRealAlert) "🚨 ${a.eventCode.ifEmpty { "ALERT" }}" else "ℹ ${a.eventCode.ifEmpty { "TEST" }}"
            text = "$tag — ${a.area.ifBlank { "Location approx." }}"
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor(theme.text))
        })
        val sub = listOfNotNull(
            a.severity.takeIf { it.isNotBlank() },
            a.durationLabel.takeIf { it.isNotBlank() }?.let { "Length: $it" },
            a.sentTime.takeIf { it.isNotBlank() }
        ).joinToString(" · ")
        if (sub.isNotBlank()) {
            pinQuickLookCard.addView(TextView(this).apply {
                text = sub
                textSize = 10.5f
                setTextColor(Color.parseColor(theme.muted))
            })
        }
        if (a.text.isNotBlank()) {
            pinQuickLookCard.addView(space(2))
            pinQuickLookCard.addView(TextView(this).apply {
                text = a.text.take(160)
                textSize = 11f
                setTextColor(Color.parseColor(theme.text))
            })
        }
        pinQuickLookCard.addView(space(6))
        pinQuickLookCard.addView(makeButton("Full Details & All Fields", theme.accent, theme.onAccent) {
            showAlertDetailDialog(a)
        })
    }

    private fun showAlertDetailDialog(a: EasAlert) {
        val scroll = ScrollView(this)
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        fun addRow(label: String, value: String) {
            if (value.isBlank()) return
            body.addView(TextView(this).apply {
                text = label
                textSize = 10.5f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.parseColor(theme.accent))
            })
            body.addView(TextView(this).apply {
                text = value
                textSize = 12.5f
                setTextColor(Color.parseColor(theme.text))
                setTextIsSelectable(true)
            })
            body.addView(space(6))
        }

        addRow("Area", a.area.ifBlank { "Unspecified / Nationwide" })
        addRow("Alert Type / Event Code", listOf(a.eventCode, a.messageType, a.status).filter { it.isNotBlank() }.distinct().joinToString(" · "))
        addRow("Event Length / Duration", a.durationLabel.ifBlank { "Not specified" })
        addRow("Severity / Urgency / Certainty", listOf(a.severity, a.urgency, a.certainty).filter { it.isNotBlank() }.joinToString(" · "))
        addRow("Category / Response", listOf(a.category, a.responseType).filter { it.isNotBlank() }.joinToString(" · "))
        addRow("Timing", listOfNotNull(
            a.sentTime.takeIf { it.isNotBlank() }?.let { "Sent: $it" },
            a.effectiveTime.takeIf { it.isNotBlank() }?.let { "Effective: $it" },
            a.onsetTime.takeIf { it.isNotBlank() }?.let { "Onset: $it" },
            a.expiresTime.takeIf { it.isNotBlank() }?.let { "Expires: $it" }
        ).joinToString("\n"))
        addRow("Warning Text", a.text)
        addRow("Instructions", a.instruction)
        if (a.lat != null && a.lon != null) {
            addRow("Map Coordinates (approx.)", "%.4f, %.4f".format(a.lat, a.lon))
        }
        addRow("Geocode / FIPS", a.geocode)

        if (a.urls.isNotEmpty()) {
            body.addView(TextView(this).apply {
                text = "URLs (tap to open)"
                textSize = 10.5f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.parseColor(theme.accent))
            })
            a.urls.forEach { u ->
                val link = TextView(this).apply {
                    text = u
                    textSize = 12f
                    setTextColor(Color.parseColor("#38BDF8"))
                    setPadding(0, dp(2), 0, dp(4))
                    setOnClickListener {
                        try {
                            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u)))
                        } catch (_: Exception) {
                            setStatus("No app found to open URL.")
                        }
                    }
                }
                body.addView(link)
            }
            body.addView(space(6))
        }

        // Complete all-fields section so nothing parsed is ever hidden
        if (a.allFields.isNotEmpty()) {
            body.addView(TextView(this).apply {
                text = "COMPLETE PARSED FIELDS (${a.allFields.size})"
                textSize = 11f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.parseColor(theme.accent))
            })
            body.addView(space(4))
            val dump = a.allFields.entries.joinToString("\n") { (k, v) -> "$k: $v" }
            body.addView(TextView(this).apply {
                text = dump
                textSize = 11f
                typeface = Typeface.MONOSPACE
                setTextColor(Color.parseColor(theme.text))
                setTextIsSelectable(true)
            })
            body.addView(space(8))
        }

        if (a.rawXml.isNotBlank()) {
            body.addView(TextView(this).apply {
                text = "RAW XML PAYLOAD"
                textSize = 11f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.parseColor(theme.accent))
            })
            body.addView(space(4))
            body.addView(TextView(this).apply {
                text = a.rawXml
                textSize = 10.5f
                typeface = Typeface.MONOSPACE
                setTextColor(Color.parseColor(theme.muted))
                setTextIsSelectable(true)
            })
        }

        scroll.addView(body)
        val fullCopy = buildString {
            append(a.source).append(" · ").append(a.eventCode).append("\n")
            if (a.area.isNotBlank()) append("Area: ").append(a.area).append("\n")
            if (a.durationLabel.isNotBlank()) append("Length: ").append(a.durationLabel).append("\n")
            if (a.text.isNotBlank()) append("\n").append(a.text).append("\n")
            if (a.urls.isNotEmpty()) append("\nURLs:\n").append(a.urls.joinToString("\n")).append("\n")
            if (a.allFields.isNotEmpty()) {
                append("\nAll Fields:\n")
                a.allFields.forEach { (k, v) -> append(k).append(": ").append(v).append("\n") }
            }
            if (a.rawXml.isNotBlank()) append("\nRaw XML:\n").append(a.rawXml)
        }
        AlertDialog.Builder(this)
            .setTitle(if (a.isRealAlert) "Alert Details · ${a.eventCode}" else "Link Test Details")
            .setView(scroll)
            .setPositiveButton("Close", null)
            .setNeutralButton("Copy All") { _, _ ->
                val cb = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cb.setPrimaryClip(ClipData.newPlainText("WARN Alert", fullCopy))
                setStatus("Copied full alert info.")
            }
            .show()
    }

    private fun saveWarnBin() {
        val data = activeWarnServer().getWarnRecordingBytes()
        if (data.isEmpty()) {
            setStatus("No PID 911 packets recorded yet. Tap Record on a PBS station first.")
            return
        }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/octet-stream"
            putExtra(Intent.EXTRA_TITLE, "pbs_warn_pid911_$stamp.bin")
        }
        startActivityForResult(intent, REQ_SAVE_WARN_BIN)
    }

    private fun handleSearchTune() {
        val q = virtualInput.text.toString().trim()
        if (KnoxvilleStations.isEastTnZip(q)) {
            val label = "Knoxville / East TN (ZIP $q)"
            StreamHolder.stations = KnoxvilleStations.resetToKnoxville(this, label)
            StreamHolder.areaLabel = label
            virtualInput.text.clear()
            rebuildStationGrid()
            setStatus("Loaded 15 Knoxville / East TN channels for ZIP $q!")
            return
        }
        val st = KnoxvilleStations.lookup(q, StreamHolder.stations)
        if (st != null) {
            if (StreamHolder.controlSecondary && AppPrefs.isDevModeEnabled(this)) {
                tuneStationOnAlertTuner(st)
            } else {
                StreamHolder.controlSecondary = false
                tuneAndStream(st)
            }
        } else {
            setStatus("Not found. Try an East TN ZIP (37902), v43, rf15, or WTNZ.")
        }
    }

    private fun openSelectedInPlayer() {
        val secondary = StreamHolder.controlSecondary
        val srv = if (secondary) StreamHolder.alertServer else StreamHolder.liveServer
        val prog = if (secondary) StreamHolder.alertSelectedProgramNumber else StreamHolder.selectedProgramNumber
        val subs = if (secondary) StreamHolder.alertSubchannels else StreamHolder.subchannels
        val sub = subs.firstOrNull { it.programNumber == prog }
        val url = if (prog != null && sub != null) {
            srv.programUrl(prog)
        } else {
            srv.streamUrl
        }
        val titleLabel = sub?.displayTitle ?: if (secondary) {
            StreamHolder.alertLabel.ifEmpty { "DualHD T1 ATSC" }
        } else {
            StreamHolder.activeLabel.ifEmpty { "DualHD Live ATSC" }
        }
        srv.openUrl(
            this,
            url,
            "video/mp2t",
            titleLabel,
            AppPrefs.getPlayerPkg(this)
        )
    }

    private fun showWelcomeFirmwareDialog() {
        val bodyBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(10))
        }
        val introTv = TextView(this).apply {
            text = "Welcome to DualHD Live v1.0.0!\n\n" +
                "IMPORTANT — FIRMWARE REQUIRED (NOT INCLUDED)\n" +
                "This app requires the tuner firmware file below (11,645 bytes) to talk to the Hauppauge WinTV-dualHD ATSC USB stick. " +
                "It is NOT bundled with this app or GitHub repo for licensing reasons. Obtain your own copy (for example from a Linux system's /lib/firmware folder or your vendor driver package) and load it once:"
            textSize = sp(12.5f)
            setTextColor(Color.parseColor(theme.text))
            setTextIsSelectable(true)
            setLineSpacing(dp(2).toFloat(), 1.0f)
        }
        bodyBox.addView(introTv)
        bodyBox.addView(space(10))

        // Tappable firmware filename chip with Copy bubble button
        val fwRow = row().apply {
            background = cardDrawable(theme.cardAlt, theme.accent, 10, strokePx = dp(1))
            setPadding(dp(10), dp(8), dp(8), dp(8))
        }
        val fwNameTv = TextView(this).apply {
            text = FW_NAME
            textSize = sp(11.5f)
            typeface = Typeface.MONOSPACE
            setTextColor(Color.parseColor(theme.accent))
            isSingleLine = false
        }
        val copyBubble = TextView(this).apply {
            text = "Copy"
            textSize = sp(11f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor(theme.onAccent))
            background = cardDrawable(theme.accent, theme.accent, 16)
            setPadding(dp(10), dp(5), dp(10), dp(5))
        }
        val doCopyFwName = {
            val cb = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cb.setPrimaryClip(ClipData.newPlainText("Firmware Filename", FW_NAME))
            copyBubble.text = "Copied!"
            Toast.makeText(this, "Copied $FW_NAME", Toast.LENGTH_SHORT).show()
            copyBubble.postDelayed({ copyBubble.text = "Copy" }, 1800)
        }
        fwRow.setOnClickListener { doCopyFwName() }
        fwNameTv.setOnClickListener { doCopyFwName() }
        copyBubble.setOnClickListener { doCopyFwName() }
        fwRow.addView(fwNameTv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            setMargins(0, 0, dp(8), 0)
        })
        fwRow.addView(copyBubble, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        bodyBox.addView(fwRow)
        bodyBox.addView(TextView(this).apply {
            text = "Tap the filename or Copy bubble above to copy it."
            textSize = sp(10.5f)
            setTextColor(Color.parseColor(theme.muted))
            setPadding(dp(2), dp(4), 0, dp(10))
        })

        val stepsTv = TextView(this).apply {
            text = "EASY QUICK START\n" +
                "1. Connect your antenna to the Hauppauge WinTV-dualHD USB tuner, and plug it into your phone with a USB OTG adapter.\n" +
                "2. Tap \"Load Firmware\" below and select $FW_NAME.\n" +
                "3. In East Tennessee? Type your ZIP code (like 37902) in the Tune box and tap Tune to load Knoxville channels. Outside East TN? Tap Manage → Scan Airwaves or Add Channel.\n" +
                "4. Tap any channel to watch live TV (VLC recommended). Open the EAS / WARN tab while tuned to a PBS station to watch live WARN alerts.\n\n" +
                "Note: Tuner 1 (second tuner) is still experimental and hidden by default. Mostly AI-coded with whi7ehusky handling hardware testing & troubleshooting. Licensed under GPLv3 — no warranty."
            textSize = sp(12.5f)
            setTextColor(Color.parseColor(theme.text))
            setTextIsSelectable(true)
            setLineSpacing(dp(2).toFloat(), 1.0f)
        }
        bodyBox.addView(stepsTv)

        val sv = ScrollView(this).apply { addView(bodyBox) }
        AlertDialog.Builder(this)
            .setTitle("Welcome & Firmware Notice")
            .setView(sv)
            .setCancelable(false)
            .setPositiveButton("Got It") { _, _ ->
                AppPrefs.setHasSeenWelcome(this, true)
                updateSelectionUi()
            }
            .setNeutralButton("Load Firmware (.fw)") { _, _ ->
                AppPrefs.setHasSeenWelcome(this, true)
                pickFirmware()
            }
            .show()
    }

    private fun confirmClearChannels() {
        AlertDialog.Builder(this)
            .setTitle("Clear Saved Channels?")
            .setMessage("This empties your channel list back to blank. In East TN you can type a 377xx, 378xx, or 379xx ZIP in the Tune box anytime to reload Knoxville channels.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Clear") { _, _ ->
                KnoxvilleStations.clearAll(this)
                StreamHolder.stations = emptyList()
                StreamHolder.areaLabel = ""
                StreamHolder.activeStationMajor = null
                StreamHolder.activeStationRf = null
                StreamHolder.activeLabel = ""
                rebuildStationGrid()
                setStatus("Channel list cleared.")
            }
            .show()
    }

    private fun showEnableDevModeDialog() {
        val warnTv = TextView(this).apply {
            text = "EXPERIMENTAL DEVELOPER / T1 DEBUG TOOLS\n\n" +
                "These tools (Auto-Diag, Paste Script, and Experimental T1 controls) are ONLY for experienced developers helping investigate Tuner 1 (LGDT3306A @ 0x0E / EM28174 TS2 / EP 0x85).\n\n" +
                "What misuse or slipups can cause:\n" +
                "• Writing invalid USB/I2C/bridge registers can freeze the tuner until you unplug and replug it.\n" +
                "• Live TV streams and background alert monitoring will stop while scripts or sweeps run.\n" +
                "• Saving bad custom overrides can break T1 initialization until cleared.\n" +
                "• Do NOT enable this unless you know what register writes do. You can disable it anytime in Settings with no PIN.\n\n" +
                "To verify you understand and want to enable these debug settings, type 9999 below."
            textSize = 12f
            setTextColor(Color.parseColor(theme.text))
            setLineSpacing(dp(2).toFloat(), 1.0f)
        }
        val codeInput = EditText(this).apply {
            hint = "Type verification code (9999)"
            inputType = InputType.TYPE_CLASS_NUMBER
            textSize = 14f
            setTextColor(Color.parseColor(theme.text))
            setHintTextColor(Color.parseColor(theme.muted))
            background = cardDrawable(theme.cardAlt, theme.border, 8)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            setSingleLine(true)
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(8))
            addView(warnTv)
            addView(space(10))
            addView(codeInput)
        }
        val sv = ScrollView(this).apply { addView(box) }
        AlertDialog.Builder(this)
            .setTitle("Enable Developer / T1 Debug?")
            .setView(sv)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Verify & Enable") { _, _ ->
                if (codeInput.text.toString().trim() == "9999") {
                    AppPrefs.setDevModeEnabled(this, true)
                    updateSelectionUi()
                    setStatus("Developer / Experimental T1 Debug Tools ENABLED.")
                } else {
                    setStatus("Verification code did not match — debug tools stayed off.")
                }
            }
            .show()
    }

    private fun showAboutDisclaimerDialog() {
        val msg = "DualHD Live v1.0.0\n" +
            "Author / Maintainer: whi7ehusky\n" +
            "GitHub: github.com/whi7ehusky\n" +
            "Contact: tpnntipline@gmail.com\n" +
            "(Info, project requests, or optional donations — donations are never expected.)\n\n" +
            "AI TRANSPARENCY\n" +
            "This project was mostly AI-coded, with whi7ehusky performing real-hardware testing, packet checks, and troubleshooting.\n\n" +
            "FIRMWARE NOTICE\n" +
            "The required firmware file (dvb-tuner-si2157-a30-01.fw) is NOT bundled or redistributed with this app.\n\n" +
            "LICENSE & NO WARRANTY (GNU GPLv3)\n" +
            "This program is free software under the GNU General Public License v3. It is distributed in the hope that it will be useful, " +
            "but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. " +
            "whi7ehusky and contributors accept no responsibility for any damage, data loss, or mishaps involving your phone, USB adapter, or TV tuner."
        val tv = TextView(this).apply {
            text = msg
            textSize = 12f
            setTextColor(Color.parseColor(theme.text))
            setPadding(dp(18), dp(14), dp(18), dp(10))
            setLineSpacing(dp(2).toFloat(), 1.0f)
        }
        AlertDialog.Builder(this)
            .setTitle("About, License & Disclaimer")
            .setView(ScrollView(this).apply { addView(tv) })
            .setPositiveButton("Close", null)
            .show()
    }

    private fun showSettingsDialog() {
        val devOn = AppPrefs.isDevModeEnabled(this)
        val skipEject = AppPrefs.getSkipEjectConfirm(this)
        val fwState = if (StreamHolder.fwBytes != null) "Ready (${StreamHolder.fwBytes!!.size}B)" else "Not loaded"
        var dlgRef: AlertDialog? = null

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor(theme.bg))
            setPadding(dp(14), dp(10), dp(14), dp(14))
        }

        fun addSection(title: String, addTopDivider: Boolean = true) {
            if (addTopDivider) {
                container.addView(space(8))
                container.addView(View(this).apply {
                    setBackgroundColor(Color.parseColor(theme.border))
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))
                container.addView(space(8))
            }
            container.addView(TextView(this).apply {
                text = title
                textSize = 10.5f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.parseColor(theme.accent))
                setPadding(dp(4), dp(2), dp(4), dp(4))
            })
        }

        fun addItem(label: String, danger: Boolean = false, onClick: () -> Unit) {
            val btn = Button(this).apply {
                text = label
                isAllCaps = false
                textSize = 12.5f
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                setTextColor(Color.parseColor(if (danger) theme.errText else theme.text))
                background = cardDrawable(theme.card, theme.border, 8)
                setPadding(dp(12), dp(10), dp(12), dp(10))
                setOnClickListener {
                    dlgRef?.dismiss()
                    onClick()
                }
            }
            container.addView(btn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(0, dp(2), 0, dp(3))
            })
        }

        // Section 1: Setup & Firmware
        addSection("SETUP & FIRMWARE", addTopDivider = false)
        addItem("Load / Reload Firmware (.fw) — $fwState") { pickFirmware() }
        addItem("Quick Start & Firmware Notice") { showWelcomeFirmwareDialog() }
        addItem("Clear Saved Channels", danger = true) { confirmClearChannels() }

        // Section 2: Playback & Display
        addSection("PLAYBACK & DISPLAY")
        addItem("Default Video Player…") { showPlayerPickerDialog() }
        addItem("Color Theme (${theme.label})…") { showThemePickerDialog() }
        addItem("Channel Layout (${AppPrefs.getChannelLayout(this)})…") { showLayoutPickerDialog() }
        addItem("Read-Ahead Buffer: ${StreamHolder.liveServer.leadInSeconds}s (tap to cycle)") {
            val next = when (StreamHolder.liveServer.leadInSeconds) {
                5 -> 3
                3 -> 1
                else -> 5
            }
            StreamHolder.liveServer.leadInSeconds = next
            AppPrefs.setLeadInSeconds(this, next)
            setStatus("Read-ahead buffer set to ${next}s.")
        }
        addItem("Auto-Tune Last Channel on Plug-In: ${if (AppPrefs.getAutoTuneOnAttach(this)) "ON" else "OFF"}") {
            val next = !AppPrefs.getAutoTuneOnAttach(this)
            AppPrefs.setAutoTuneOnAttach(this, next)
            setStatus("Auto-tune on plug-in: ${if (next) "ON" else "OFF"}")
        }
        addItem("Reset Eject Confirmation Popup (${if (skipEject) "Hidden" else "Active"})") {
            AppPrefs.setSkipEjectConfirm(this, false)
            setStatus("Eject confirmation popup re-enabled.")
        }
        addItem("Stop All Streams") {
            stopAllStreaming()
            StreamHolder.activeLocked = false
            StreamHolder.alertLocked = false
            StreamHolder.alertStationRf = null
            StreamHolder.alertLabel = ""
            StreamHolder.subchannels = emptyList()
            StreamHolder.selectedProgramNumber = null
            StreamHolder.alertSubchannels = emptyList()
            StreamHolder.alertSelectedProgramNumber = null
            rebuildSubchannelChips()
            updateSelectionUi()
            setStatus("All streams stopped.")
        }
        addItem("Eject / Disconnect USB", danger = true) { confirmOrEjectUsb() }

        // Section 3: Alerts & Background
        addSection("ALERTS & BACKGROUND")
        addItem("Copy Live TV Stream URL (:8080/live.ts)") {
            val cb = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cb.setPrimaryClip(ClipData.newPlainText("ATSC TV URL", StreamHolder.liveServer.streamUrl))
            setStatus("Copied ${StreamHolder.liveServer.streamUrl}")
        }
        addItem("Notify on CMAC Link Tests: ${if (AppPrefs.getNotifyLinkTests(this)) "ON" else "OFF"}") {
            val next = !AppPrefs.getNotifyLinkTests(this)
            AppPrefs.setNotifyLinkTests(this, next)
            setStatus("Notify on Link Tests: ${if (next) "ON" else "OFF"}")
        }
        addItem("Send Test Alert Notification") {
            val test = EasAlert(9999, "IPAWS", "TEST", "DualHD Live alert notification test.", System.currentTimeMillis(), isRealAlert = true)
            sendAlertNotification(applicationContext, test)
            setStatus("Sent test alert notification.")
        }
        addItem("EAS / WARN Saved Alert Log (${WarnAlertStore.loadAll(this).size})") { showEasLogDialog() }
        addItem("Battery Optimization (Set Unrestricted)") {
            try {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            } catch (_: Exception) {
                setStatus("Open Settings → Apps → DualHD Live → Battery → Unrestricted.")
            }
        }

        // Section 4: Developer / Experimental T1
        addSection("DEVELOPER & EXPERIMENTAL T1")
        if (!devOn) {
            addItem("Enable Experimental T1 Debug Tools…") { showEnableDevModeDialog() }
        } else {
            addItem("Disable Experimental T1 Debug Tools (No PIN)") {
                AppPrefs.setDevModeEnabled(this, false)
                AppPrefs.setDualPbsAutoMonitor(this, false)
                AppPrefs.setAlertRadioAutoPbs(this, false)
                StreamHolder.controlSecondary = false
                StreamHolder.alertServer.stop()
                StreamHolder.alertLocked = false
                StreamHolder.alertStationRf = null
                StreamHolder.alertLabel = ""
                updateSelectionUi()
                setStatus("Developer / T1 Debug Tools disabled.")
            }
            addItem("Swap Primary TV Tuner (Now: ${tunerName(StreamHolder.selectedTuner)})") {
                if (StreamHolder.isTuning || StreamHolder.isScanning || StreamHolder.isAlertTuning) return@addItem
                stopAllStreaming()
                StreamHolder.selectedTuner = if (StreamHolder.selectedTuner == 0) 1 else 0
                StreamHolder.activeLocked = false
                StreamHolder.alertLocked = false
                StreamHolder.alertStationRf = null
                StreamHolder.alertLabel = ""
                StreamHolder.subchannels = emptyList()
                StreamHolder.selectedProgramNumber = null
                StreamHolder.alertSubchannels = emptyList()
                StreamHolder.alertSelectedProgramNumber = null
                updateSelectionUi()
                rebuildSubchannelChips()
                setStatus("Primary TV Tuner set to ${tunerName(StreamHolder.selectedTuner)}.")
            }
            addItem("T1 Auto-Monitor PBS: ${if (AppPrefs.getDualPbsAutoMonitor(this)) "ON" else "OFF"}") {
                val next = !AppPrefs.getDualPbsAutoMonitor(this)
                AppPrefs.setDualPbsAutoMonitor(this, next)
                AppPrefs.setAlertRadioAutoPbs(this, next)
                if (next && StreamHolder.tuner != null) {
                    tuneBestPbsStation(manual = true)
                } else {
                    StreamHolder.alertServer.stop()
                    StreamHolder.alertLocked = false
                    StreamHolder.alertStationRf = null
                    StreamHolder.alertLabel = ""
                    updateSelectionUi()
                    setStatus("T1 auto-monitor PBS: ${if (next) "ON" else "OFF"}")
                }
            }
            addItem("Copy Alert Tuner URL (:8081/live.ts)") {
                val cb = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cb.setPrimaryClip(ClipData.newPlainText("ATSC Alert URL", StreamHolder.alertServer.streamUrl))
                setStatus("Copied ${StreamHolder.alertServer.streamUrl}")
            }
            addItem("Clear Saved T1 Custom Overrides", danger = true) {
                AppPrefs.clearT1CustomOverrides(this)
                StreamHolder.tuner?.apply {
                    t1CustomEm = emptyList()
                    t1CustomLg = emptyList()
                    t1UseAlt1 = false
                }
                setStatus("Cleared saved T1 overrides.")
            }
        }

        // Section 5: About & License
        addSection("ABOUT & LICENSE")
        container.addView(TextView(this).apply {
            text = "DualHD Live v1.0.0 · by whi7ehusky\nMostly AI-coded with whi7ehusky testing & troubleshooting.\nContact: tpnntipline@gmail.com (info, requests, optional donations)\nLicense: GNU GPLv3 · No warranty."
            textSize = 11f
            setTextColor(Color.parseColor(theme.muted))
            setPadding(dp(4), dp(2), dp(4), dp(6))
        })
        addItem("About, License & Full Disclaimer") { showAboutDisclaimerDialog() }

        val sv = ScrollView(this).apply { addView(container) }
        dlgRef = AlertDialog.Builder(this)
            .setTitle("Settings · v1.0.0")
            .setView(sv)
            .setNegativeButton("Close", null)
            .create()
        dlgRef?.show()
    }

    private fun showLayoutPickerDialog() {
        val labels = arrayOf("Grid (2 Columns)", "List (Clean Rows)", "Compact (3 Columns)")
        val keys = arrayOf("GRID", "LIST", "COMPACT")
        val checked = keys.indexOf(AppPrefs.getChannelLayout(this)).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle("Channel Layout")
            .setSingleChoiceItems(labels, checked) { dlg, which ->
                AppPrefs.setChannelLayout(this, keys[which])
                dlg.dismiss()
                rebuildStationGrid()
                setStatus("Layout: ${labels[which]}")
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showPlayerPickerDialog() {
        val probe = Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(StreamHolder.liveServer.streamUrl), "video/mp2t")
        val resolved = packageManager.queryIntentActivities(probe, 0)
        val labels = ArrayList<String>()
        val pkgs = ArrayList<String>()
        labels.add("VLC (Default)")
        pkgs.add("")
        labels.add("Always Ask")
        pkgs.add("ASK")
        resolved.forEach { ri ->
            val pkg = ri.activityInfo.packageName
            if (!pkgs.contains(pkg)) {
                labels.add(ri.loadLabel(packageManager).toString())
                pkgs.add(pkg)
            }
        }
        val current = AppPrefs.getPlayerPkg(this)
        val checked = pkgs.indexOf(current).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle("Default Video Player")
            .setSingleChoiceItems(labels.toTypedArray(), checked) { dlg, which ->
                AppPrefs.setPlayerPkg(this, pkgs[which])
                setStatus("Player set to: ${labels[which]}")
                dlg.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showThemePickerDialog() {
        val names = AppThemes.ALL.map { it.label }.toTypedArray()
        val checked = AppThemes.ALL.indexOfFirst { it.id == theme.id }.coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle("Color Theme")
            .setSingleChoiceItems(names, checked) { dlg, which ->
                val chosen = AppThemes.ALL[which]
                AppPrefs.setTheme(this, chosen.id)
                theme = chosen
                dlg.dismiss()
                buildUi()
                setStatus("Theme: ${chosen.label}")
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun handleIncomingEasAlert(alert: EasAlert) {
        val enriched = if (alert.lat == null || alert.lon == null) {
            val pt = UsGeoLookup.resolve(alert)
            if (pt != null) alert.copy(lat = pt.first, lon = pt.second) else alert
        } else alert
        WarnAlertStore.addOrUpdate(applicationContext, enriched)
        val stamp = SimpleDateFormat("MM/dd HH:mm", Locale.US).format(Date(enriched.timestampMs))
        val prefix = if (enriched.isRealAlert) "🚨" else "ℹ"
        val areaBit = if (enriched.area.isNotBlank()) " · ${enriched.area}" else ""
        AppPrefs.appendEasLog(applicationContext, "[$stamp] $prefix ${enriched.originator}-${enriched.eventCode}$areaBit ${enriched.text}".trim())
        sendAlertNotification(applicationContext, enriched)
        StreamHolder.onEasListener?.invoke(enriched)
    }

    private fun handleEasAlert(alert: EasAlert) {
        updateEasSummary()
        renderWarnStatus(activeWarnServer().getWarnStatus())
        val tag = if (alert.isRealAlert) "🚨 Alert" else "Link Test"
        setStatus("$tag: ${alert.originator} ${alert.eventCode}")
    }

    private fun sendAlertNotification(ctx: Context, alert: EasAlert) {
        try {
            if (!alert.isRealAlert && !AppPrefs.getNotifyLinkTests(ctx)) return
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                nm.createNotificationChannel(
                    NotificationChannel(CH_REAL_ALERTS, "Emergency Alerts (IPAWS/EAS)", NotificationManager.IMPORTANCE_HIGH).apply {
                        description = "Live emergency alerts from PBS WARN PID 0x0911 and ATSC EAS"
                        enableVibration(true)
                    }
                )
                nm.createNotificationChannel(
                    NotificationChannel(CH_SYSTEM_TESTS, "WARN Link Tests", NotificationManager.IMPORTANCE_LOW).apply {
                        description = "Optional silent notifications for CMAC System Link Tests"
                    }
                )
            }
            val channelId = if (alert.isRealAlert) CH_REAL_ALERTS else CH_SYSTEM_TESTS
            val openIntent = Intent(ctx, MainActivity::class.java).apply {
                putExtra(EXTRA_OPEN_TAB, "EAS")
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            val pi = PendingIntent.getActivity(ctx, alert.eventId and 0x7FFF, openIntent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val title = if (alert.isRealAlert) "🚨 ${alert.originator} · ${alert.eventCode}" else "WARN ${alert.eventCode}"
            val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Notification.Builder(ctx, channelId)
            } else {
                @Suppress("DEPRECATION")
                Notification.Builder(ctx)
            }
            val notif = builder
                .setSmallIcon(android.R.drawable.ic_dialog_alert)
                .setContentTitle(title)
                .setContentText(alert.text)
                .setStyle(Notification.BigTextStyle().bigText(alert.text))
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build()
            nm.notify(5000 + (alert.eventId and 0x0FFF), notif)
        } catch (_: Exception) {}
    }

    private fun confirmOrEjectUsb() {
        if (StreamHolder.tuner == null) return
        if (StreamHolder.activeTab == "TV" || AppPrefs.getSkipEjectConfirm(this)) {
            ejectUsb()
            return
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(10), dp(20), dp(4))
        }
        val summary = buildString {
            append("Stop USB streaming and safely eject WinTV-dualHD?\n\n")
            append("• ${tunerName(StreamHolder.selectedTuner)}: ")
            append(if (StreamHolder.activeLabel.isNotBlank()) StreamHolder.activeLabel else "idle")
            append("\n• ${tunerName(StreamHolder.alertTunerIndex)}: ")
            append(if (StreamHolder.alertLabel.isNotBlank()) StreamHolder.alertLabel else "idle")
        }
        box.addView(TextView(this).apply {
            text = summary
            textSize = 13f
            setTextColor(Color.parseColor(theme.text))
        })
        val skipCheck = CheckBox(this).apply {
            text = "Don't show this again"
            setTextColor(Color.parseColor(theme.muted))
        }
        box.addView(space(6))
        box.addView(skipCheck)
        AlertDialog.Builder(this)
            .setTitle("Eject USB Tuner?")
            .setView(box)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Eject USB") { _, _ ->
                if (skipCheck.isChecked) AppPrefs.setSkipEjectConfirm(this, true)
                ejectUsb()
            }
            .show()
    }

    private fun ejectUsb() {
        stopAllStreaming()
        try {
            StreamHolder.tuner?.close()
        } catch (_: Exception) {}
        StreamHolder.tuner = null
        StreamHolder.activeConn = null
        StreamHolder.fwReadyByTuner = booleanArrayOf(false, false)
        StreamHolder.isUsbOpening = false
        StreamHolder.isTuning = false
        StreamHolder.isAlertTuning = false
        StreamHolder.isScanning = false
        StreamHolder.activeLocked = false
        StreamHolder.alertLocked = false
        StreamHolder.activeStationRf = null
        StreamHolder.alertStationRf = null
        StreamHolder.activeLabel = ""
        StreamHolder.alertLabel = ""
        StreamHolder.lastAlertStatsLine = "Alert tuner idle"
        StreamHolder.lastAlertEpInfo = ""
        StreamHolder.subchannels = emptyList()
        StreamHolder.selectedProgramNumber = null
        StreamHolder.alertSubchannels = emptyList()
        StreamHolder.alertSelectedProgramNumber = null
        rebuildSubchannelChips()
        updateSelectionUi()
        setStatus("USB safely ejected — you can unplug now.")
    }

    private fun updateEasSummary() {
        if (!::easSummaryView.isInitialized) return
        val count = WarnAlertStore.loadAll(this).size
        easSummaryView.text = if (count > 0) "EAS: $count ▾" else "EAS: 0"
        easSummaryView.setTextColor(Color.parseColor(if (count > 0) theme.accent else theme.muted))
    }

    private fun showEasLogDialog() {
        val log = AppPrefs.loadEasLog(this)
        val body = if (log.isEmpty()) {
            "No digital EAS (SCTE-18 table 0xD8) or WARN alerts received yet.\n\nNote: Classic analog audio SAME beeps sit inside AC-3 audio; this monitors PBS WARN PID 0x0911 and digital PSIP EAS tables."
        } else {
            log.joinToString("\n\n")
        }
        AlertDialog.Builder(this)
            .setTitle("EAS Digital Alert Log")
            .setMessage(body)
            .setPositiveButton("Close", null)
            .setNeutralButton("Clear") { _, _ -> confirmClearAlerts() }
            .show()
    }

    private fun rebuildSubchannelChips() {
        if (!::subchannelRow.isInitialized || !::subchannelScroll.isInitialized || !::playlistBtn.isInitialized) return
        subchannelRow.removeAllViews()
        val secondary = StreamHolder.controlSecondary
        val subs = if (secondary) StreamHolder.alertSubchannels else StreamHolder.subchannels
        val selProg = if (secondary) StreamHolder.alertSelectedProgramNumber else StreamHolder.selectedProgramNumber
        val activePort = if (secondary) "8081" else "8080"
        val tLabel = if (secondary) "T${StreamHolder.alertTunerIndex}" else "T${StreamHolder.selectedTuner}"
        val selCol = if (secondary) tunerColor(StreamHolder.alertTunerIndex) else theme.ok
        val selTextCol = if (secondary) "#090C11" else "#052E16"
        if (subs.isEmpty()) {
            subchannelScroll.visibility = View.GONE
            playlistBtn.visibility = View.GONE
            return
        }
        subchannelScroll.visibility = View.VISIBLE
        playlistBtn.visibility = View.VISIBLE
        playlistBtn.text = "All Subchannels on $tLabel (M3U · $activePort)"

        subs.forEach { s ->
            val selected = selProg == s.programNumber
            val chipLabel = if (s.codecSummary.isNotEmpty()) "${s.displayTitle}\n${s.codecSummary}" else s.displayTitle
            val btn = Button(this).apply {
                text = chipLabel
                isAllCaps = false
                textSize = 11f
                setPadding(dp(12), dp(6), dp(12), dp(6))
                if (selected) {
                    background = cardDrawable(selCol, selCol, 8)
                    setTextColor(Color.parseColor(selTextCol))
                } else {
                    background = cardDrawable(theme.cardAlt, theme.border, 8)
                    setTextColor(Color.parseColor(theme.text))
                }
                setOnClickListener {
                    if (secondary) {
                        StreamHolder.alertSelectedProgramNumber = s.programNumber
                    } else {
                        StreamHolder.selectedProgramNumber = s.programNumber
                    }
                    rebuildSubchannelChips()
                    updateSelectionUi()
                    setStatus("Selected ${s.displayTitle} on $tLabel (port $activePort) — tap Watch!")
                }
            }
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.setMargins(0, 0, dp(6), 0)
            subchannelRow.addView(btn, lp)
        }
    }

    private fun rebuildStationGrid() {
        if (!::stationGrid.isInitialized || !::areaView.isInitialized) return
        stationGrid.removeAllViews()
        stationButtons.clear()
        areaView.text = StreamHolder.areaLabel
        val layout = AppPrefs.getChannelLayout(this)

        if (::layoutGridBtn.isInitialized && ::layoutListBtn.isInitialized && ::layoutCompactBtn.isInitialized) {
            fun styleLayoutBtn(btn: Button, active: Boolean) {
                btn.background = cardDrawable(if (active) theme.accent else theme.cardAlt, if (active) theme.accent else theme.border, 8)
                btn.setTextColor(Color.parseColor(if (active) theme.onAccent else theme.text))
            }
            styleLayoutBtn(layoutGridBtn, layout == "GRID")
            styleLayoutBtn(layoutListBtn, layout == "LIST")
            styleLayoutBtn(layoutCompactBtn, layout == "COMPACT")
        }

        val wDp = screenWidthDp()
        val cols = when (layout) {
            "LIST" -> if (wDp >= 720) 2 else 1
            "COMPACT" -> when {
                wDp >= 840 -> 5
                wDp >= 600 -> 4
                wDp < 360 -> 2
                else -> 3
            }
            else -> when {
                wDp >= 840 -> 4
                wDp >= 600 -> 3
                wDp < 330 -> 1
                else -> 2
            }
        }

        val stations = StreamHolder.stations
        if (stations.isEmpty()) {
            val emptyCard = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = cardDrawable(theme.card, theme.border, 12)
                setPadding(dp(16), dp(16), dp(16), dp(16))
            }
            emptyCard.addView(TextView(this).apply {
                text = "No channels saved yet"
                textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.parseColor(theme.text))
            })
            emptyCard.addView(space(4))
            emptyCard.addView(TextView(this).apply {
                text = "• Live in East Tennessee? Type your ZIP code (like 37902, 37804, or 37705) in the Tune box above and tap Tune to load the Knoxville channel list.\n• Live somewhere else? Tap Manage above and choose Scan Airwaves (RF 2–36) or Add Channel."
                textSize = 12f
                setTextColor(Color.parseColor(theme.muted))
                setLineSpacing(dp(2).toFloat(), 1.0f)
            })
            stationGrid.addView(emptyCard)
            updateSelectionUi()
            return
        }
        var idx = 0
        while (idx < stations.size) {
            val r = row()
            for (c in 0 until cols) {
                val pos = idx + c
                if (pos < stations.size) {
                    val st = stations[pos]
                    val btn = Button(this).apply {
                        isAllCaps = false
                        textSize = when (layout) {
                            "COMPACT" -> 10.5f
                            "LIST" -> 13f
                            else -> 12f
                        }
                        gravity = if (layout == "LIST") (Gravity.START or Gravity.CENTER_VERTICAL) else Gravity.CENTER
                        setPadding(
                            dp(if (layout == "COMPACT") 6 else 10),
                            dp(if (layout == "LIST") 10 else if (layout == "COMPACT") 9 else 12),
                            dp(if (layout == "COMPACT") 6 else 10),
                            dp(if (layout == "LIST") 10 else if (layout == "COMPACT") 9 else 12)
                        )
                        setOnClickListener {
                            if (StreamHolder.controlSecondary) {
                                tuneStationOnAlertTuner(st)
                            } else {
                                tuneAndStream(st)
                            }
                        }
                        setOnLongClickListener {
                            showStationOptionsDialog(st, pos)
                            true
                        }
                    }
                    stationButtons[st.rfChannel] = btn
                    r.addView(btn, weight1())
                } else {
                    r.addView(LinearLayout(this), weight1())
                }
            }
            stationGrid.addView(r)
            stationGrid.addView(space(if (layout == "LIST") 4 else 6))
            idx += cols
        }
        updateSelectionUi()
    }

    private fun showStationOptionsDialog(st: KnoxvilleStation, index: Int) {
        val list = StreamHolder.stations
        val devOn = AppPrefs.isDevModeEnabled(this)
        val items = if (devOn) {
            arrayOf(
                "Tune on ${tunerName(StreamHolder.selectedTuner)} (TV)",
                "Tune on ${tunerName(StreamHolder.alertTunerIndex)} (Experimental T1)",
                "Move Up",
                "Move Down",
                "Move to Top",
                "Move to Bottom",
                "Remove Channel"
            )
        } else {
            arrayOf(
                "Watch / Tune Channel",
                "Move Up",
                "Move Down",
                "Move to Top",
                "Move to Bottom",
                "Remove Channel"
            )
        }
        AlertDialog.Builder(this)
            .setTitle("${st.virtualMajor} ${st.callsign} (${st.network}) · RF ${st.rfChannel}")
            .setItems(items) { _, which ->
                val action = if (devOn) which else if (which == 0) 0 else which + 1
                when (action) {
                    0 -> {
                        StreamHolder.controlSecondary = false
                        rebuildSubchannelChips()
                        tuneAndStream(st)
                    }
                    1 -> {
                        StreamHolder.controlSecondary = true
                        if (AppPrefs.getDualPbsAutoMonitor(this)) {
                            AppPrefs.setDualPbsAutoMonitor(this, false)
                            AppPrefs.setAlertRadioAutoPbs(this, false)
                        }
                        rebuildSubchannelChips()
                        tuneStationOnAlertTuner(st)
                    }
                    2 -> if (index > 0) moveStation(index, index - 1)
                    3 -> if (index < list.lastIndex) moveStation(index, index + 1)
                    4 -> if (index > 0) moveStation(index, 0)
                    5 -> if (index < list.lastIndex) moveStation(index, list.lastIndex)
                    6 -> {
                        val remaining = list.filterNot { it.rfChannel == st.rfChannel && it.virtualMajor == st.virtualMajor }
                        StreamHolder.stations = remaining
                        if (remaining.isEmpty()) {
                            KnoxvilleStations.clearAll(this)
                            StreamHolder.areaLabel = ""
                        } else {
                            KnoxvilleStations.save(this, remaining)
                        }
                        rebuildStationGrid()
                        setStatus("Removed ${st.virtualMajor} ${st.callsign}.")
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun moveStation(from: Int, to: Int) {
        val next = StreamHolder.stations.toMutableList()
        if (from !in next.indices || to !in next.indices) return
        val item = next.removeAt(from)
        next.add(to, item)
        StreamHolder.stations = next
        KnoxvilleStations.save(this, next)
        rebuildStationGrid()
        setStatus("Moved ${item.virtualMajor} ${item.callsign} to #${to + 1}.")
    }

    private fun tuneStationOnAlertTuner(st: KnoxvilleStation) {
        val t = StreamHolder.tuner ?: run { setStatus("Connect USB first."); return }
        val conn = StreamHolder.activeConn ?: return
        if (StreamHolder.isAlertTuning || StreamHolder.isScanning) {
            setStatus("Secondary tuner is busy — one moment…")
            return
        }
        val idx = StreamHolder.alertTunerIndex
        val fw = StreamHolder.fwBytes
        val label = "${st.virtualMajor} ${st.callsign} (${st.network}) · RF ${st.rfChannel}"
        StreamHolder.alertStationRf = st.rfChannel
        StreamHolder.alertLabel = label
        StreamHolder.alertLocked = false
        StreamHolder.alertSubchannels = emptyList()
        StreamHolder.alertSelectedProgramNumber = null
        StreamHolder.isAlertTuning = true
        rebuildSubchannelChips()
        updateSelectionUi()
        thread {
            try {
                StreamHolder.alertServer.stop()
                if (!StreamHolder.fwReadyByTuner[idx] && fw != null) {
                    setStatus("Flashing ${tunerName(idx)}…")
                    t.flashSi2157Firmware(idx, fw) { d, tot ->
                        setStatus("Flashing T$idx FW $d/$tot…")
                    }
                    StreamHolder.fwReadyByTuner[idx] = true
                }
                val m70 = AppPrefs.getT1Mpeg70(this)
                val m71 = AppPrefs.getT1Mpeg71(this)
                val pktSz = AppPrefs.getT1PktSize(this).let { if (it >= 0) it else 0x40 }
                t.t1BridgeR5c = AppPrefs.getT1BridgeR5c(this)
                t.t1BridgeR5f = AppPrefs.getT1BridgeR5f(this)
                t.t1BridgeR50 = AppPrefs.getT1BridgeR50(this)
                t.t1BridgeR0d = AppPrefs.getT1BridgeR0d(this)
                t.t1CustomEm = AppPrefs.parseRegPairs(AppPrefs.getT1CustomEm(this))
                t.t1CustomLg = AppPrefs.parseRegPairs(AppPrefs.getT1CustomLg(this))
                t.t1UseAlt1 = AppPrefs.getT1UseAlt1(this)
                val report = t.tuneAtsc(idx, st.centerHz, mpeg70Override = m70, mpeg71Override = m71)
                val locked = report.demod.locked
                StreamHolder.alertLocked = locked
                StreamHolder.isAlertTuning = false
                StreamHolder.alertRfLine = "${tunerName(idx)}: ${report.rssiDbm} dBm · ${if (locked) "LOCKED" else "No Lock"} · SNR %.1f dB".format(report.demod.snrDb)
                updateSelectionUi()
                val pair = t.findBulkInEndpoint(idx) ?: return@thread
                t.ensureClaimed(pair.first)
                StreamHolder.alertServer.start(
                    tuner = t,
                    tunerIndex = idx,
                    epIn = pair.second,
                    conn = conn,
                    stationTitle = label,
                    onStatus = {},
                    onStats = { s ->
                        val syncStr = if (s.syncLocked) "SYNC" else "NO SYNC"
                        StreamHolder.lastAlertStatsLine = "%.2f MB/s · %s · %s".format(s.mbPerSec, syncStr, s.readerMode)
                        if (StreamHolder.controlSecondary) {
                            StreamHolder.onStatsListener?.invoke(StreamHolder.lastAlertStatsLine)
                        }
                        if (activeWarnServer() === StreamHolder.alertServer) {
                            StreamHolder.onWarnListener?.invoke(StreamHolder.alertServer.getWarnStatus())
                        }
                    },
                    onSubchannels = { list ->
                        StreamHolder.alertSubchannels = list
                        if (StreamHolder.alertSelectedProgramNumber == null && list.isNotEmpty()) {
                            StreamHolder.alertSelectedProgramNumber = list.first().programNumber
                        }
                        StreamHolder.onSubchannelsListener?.invoke()
                        updateSelectionUi()
                    },
                    onEasAlert = { alert -> handleIncomingEasAlert(alert) },
                    onEpgBatch = { batch ->
                        val count = EpgStore.mergeEvents(applicationContext, batch)
                        StreamHolder.onEpgListener?.invoke(count)
                    },
                    onWarnUpdate = { stWarn ->
                        if (activeWarnServer() === StreamHolder.alertServer) {
                            StreamHolder.onWarnListener?.invoke(stWarn)
                        }
                    },
                    preferBulkTransfer = true,
                    pktSize = pktSz
                )
                val epHex = (pair.second.address and 0xFF).toString(16).uppercase()
                val r5f = try { "0x" + t.readReg(0x5F).toString(16).uppercase() } catch (_: Exception) { "?" }
                StreamHolder.lastAlertEpInfo = "EP 0x$epHex · R5F=$r5f · pkt=0x${pktSz.toString(16).uppercase()}"
                setStatus("${tunerName(idx)} tuned $label (port 8081)!")
            } catch (e: Exception) {
                StreamHolder.isAlertTuning = false
                StreamHolder.alertLocked = false
                updateSelectionUi()
                setStatus("T$idx tune error: ${e.message}")
            }
        }
    }

    private fun addManualChannel() {
        val maj = addMajorInput.text.toString().trim().toIntOrNull()
        val rf = addRfInput.text.toString().trim().toIntOrNull()
        val name = addNameInput.text.toString().trim().ifEmpty { "CH ${maj ?: rf ?: 0}" }
        val mhz = rf?.let { AtscChannelPlan.rfToCenterMHz(it) }
        if (maj == null || maj !in 1..99 || rf == null || mhz == null) {
            setStatus("Enter virtual ch (1–99) and FCC RF channel (2–36).")
            return
        }
        val newSt = KnoxvilleStation(maj, name, "OTA", rf, mhz)
        val updated = (StreamHolder.stations.filterNot { it.rfChannel == rf } + newSt)
            .sortedBy { it.virtualMajor }
        StreamHolder.stations = updated
        KnoxvilleStations.save(this, updated)
        addMajorInput.text.clear()
        addNameInput.text.clear()
        addRfInput.text.clear()
        rebuildStationGrid()
        setStatus("Saved ${newSt.virtualMajor} ${newSt.callsign} (RF $rf · $mhz MHz).")
    }

    private fun lookupZip(rawZip: String) {
        val zip = rawZip.trim()
        if (!Regex("^\\d{5}$").matches(zip)) {
            setStatus("Enter a 5-digit US ZIP code.")
            return
        }
        setStatus("Looking up ZIP $zip…")
        thread {
            try {
                val conn = (URL("https://api.zippopotam.us/us/$zip").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5000
                    readTimeout = 5000
                }
                if (conn.responseCode != 200) {
                    setStatus("ZIP $zip not found.")
                    return@thread
                }
                val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                val place = json.getJSONArray("places").getJSONObject(0)
                val city = place.getString("place name")
                val state = place.getString("state abbreviation")
                val label = "$city, $state ($zip)"
                StreamHolder.areaLabel = label
                KnoxvilleStations.saveAreaLabel(applicationContext, label)
                StreamHolder.onUiRefreshListener?.invoke()
                setStatus("Area set to $label. Tap Scan Airwaves (RF 2–36) for real local stations (no free ZIP-to-station API exists).")
            } catch (e: Exception) {
                setStatus("ZIP lookup error: ${e.message}")
            }
        }
    }

    private fun openWeb(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: Exception) {
            setStatus("No browser available.")
        }
    }

    private fun scanAirwaves() {
        val t = StreamHolder.tuner ?: run { setStatus("Connect USB first."); return }
        val conn = StreamHolder.activeConn ?: return
        if (StreamHolder.isTuning || StreamHolder.isScanning) {
            setStatus("Already busy — wait a moment.")
            return
        }
        StreamHolder.isScanning = true
        val tunerIdx = StreamHolder.selectedTuner
        val fw = StreamHolder.fwBytes
        thread {
            val found = ArrayList<KnoxvilleStation>()
            try {
                StreamHolder.liveServer.stop()
                LiveStreamService.stop(this)

                if (!StreamHolder.fwReady && fw != null) {
                    setStatus("Flashing Si2157 before scan…")
                    t.flashSi2157Firmware(tunerIdx, fw) { d, tot ->
                        setStatus("Auto-flashing FW $d/$tot…")
                    }
                    StreamHolder.fwReady = true
                }

                val pair = t.findBulkInEndpoint(tunerIdx)
                if (pair == null) {
                    setStatus("Bulk IN endpoint not found.")
                    return@thread
                }
                t.ensureClaimed(pair.first)

                for (rf in 2..36) {
                    val mhz = AtscChannelPlan.rfToCenterMHz(rf) ?: continue
                    val hz = mhz.toLong() * 1_000_000L
                    setStatus("Scanning RF $rf ($mhz MHz) · ${found.size} found…")
                    val rssi = try { t.probeRssi(tunerIdx, hz) } catch (_: Exception) { -120 }
                    if (rssi < -85) continue
                    val rep = try { t.tuneAtsc(tunerIdx, hz, fastScan = true) } catch (_: Exception) { null }
                    if (rep != null && rep.demod.locked) {
                        val st = TvctScanner.scanChannelIdentity(t, tunerIdx, pair.second, conn, rf, mhz)
                        found.add(st)
                    }
                }

                if (found.isNotEmpty()) {
                    val sorted = found.sortedBy { it.virtualMajor }
                    StreamHolder.stations = sorted
                    KnoxvilleStations.save(applicationContext, sorted)
                    StreamHolder.onUiRefreshListener?.invoke()
                    setStatus("Scan complete! Saved ${sorted.size} real ATSC 1.0 stations.")
                } else {
                    setStatus("Scan finished — no locked channels found. Check antenna position.")
                }
            } catch (e: Exception) {
                setStatus("Scan error: ${e.message}")
            } finally {
                StreamHolder.isScanning = false
            }
        }
    }

    private fun stopAllStreaming() {
        StreamHolder.liveServer.stop()
        StreamHolder.alertServer.stop()
        LiveStreamService.stop(this)
        StreamHolder.lastStatsLine = "Stream idle"
        StreamHolder.lastAlertStatsLine = "Alert tuner idle"
        StreamHolder.onStatsListener?.invoke(StreamHolder.lastStatsLine)
    }

    private fun refreshStatsFooter() {
        if (!::statsView.isInitialized) return
        statsView.text = if (StreamHolder.controlSecondary) {
            "${tunerName(StreamHolder.alertTunerIndex)}: ${StreamHolder.lastAlertStatsLine}"
        } else {
            "${tunerName(StreamHolder.selectedTuner)}: ${StreamHolder.lastStatsLine}"
        }
    }

    private fun updateSelectionUi() = runOnUiThread {
        refreshStatsFooter()
        if (!::connectBtn.isInitialized || !::nowPlayingView.isInitialized || !::openPlayerBtn.isInitialized) {
            return@runOnUiThread
        }

        // USB button + persistent header Eject button + Dev Mode T1 visibility
        val usbConnected = StreamHolder.tuner != null
        val devOn = AppPrefs.isDevModeEnabled(this)
        if (!devOn) StreamHolder.controlSecondary = false
        if (::dualTunerRow.isInitialized) {
            dualTunerRow.visibility = if (devOn) View.VISIBLE else View.GONE
        }
        if (::devDiagSection.isInitialized) {
            devDiagSection.visibility = if (devOn) View.VISIBLE else View.GONE
        }
        if (::autoPbsBtn.isInitialized) {
            autoPbsBtn.text = if (AppPrefs.getDualPbsAutoMonitor(this)) "T1 PBS: ON" else "T1 PBS: FREE"
        }
        if (::fwBannerView.isInitialized) {
            fwBannerView.visibility = if (StreamHolder.fwBytes == null) View.VISIBLE else View.GONE
        }
        if (::ejectBtn.isInitialized) {
            ejectBtn.visibility = if (usbConnected) View.VISIBLE else View.GONE
        }
        val t0Col = tunerColor(StreamHolder.selectedTuner)
        val t1Col = tunerColor(StreamHolder.alertTunerIndex)
        val selSec = StreamHolder.controlSecondary
        if (::t0BadgeView.isInitialized) {
            val t0Txt = when {
                !usbConnected -> "idle"
                StreamHolder.isTuning -> "tuning…"
                StreamHolder.activeLocked -> StreamHolder.activeLabel.substringBefore(" ·")
                StreamHolder.activeLabel.isNotBlank() -> StreamHolder.activeLabel.substringBefore(" ·")
                else -> "ready"
            }
            val pfx0 = if (!selSec) "▸ " else "● "
            t0BadgeView.text = "$pfx0${tunerName(StreamHolder.selectedTuner)}: $t0Txt"
            t0BadgeView.setTextColor(Color.parseColor(t0Col))
            val bg0 = if (!selSec) theme.cardAlt else theme.card
            t0BadgeView.background = cardDrawable(bg0, t0Col, 8, strokePx = dp(if (!selSec) 3 else 1))
        }
        if (::t1BadgeView.isInitialized) {
            val t1Txt = when {
                !usbConnected -> "idle"
                StreamHolder.isAlertTuning -> "tuning…"
                StreamHolder.alertLocked -> StreamHolder.alertLabel.substringBefore(" ·")
                AppPrefs.getDualPbsAutoMonitor(this) -> "PBS auto"
                else -> "free"
            }
            val pfx1 = if (selSec) "▸ " else "● "
            t1BadgeView.text = "$pfx1${tunerName(StreamHolder.alertTunerIndex)}: $t1Txt"
            t1BadgeView.setTextColor(Color.parseColor(t1Col))
            val bg1 = if (selSec) theme.cardAlt else theme.card
            t1BadgeView.background = cardDrawable(bg1, t1Col, 8, strokePx = dp(if (selSec) 3 else 1))
        }
        when {
            usbConnected && StreamHolder.fwReady -> {
                val both = StreamHolder.fwReadyByTuner[0] && StreamHolder.fwReadyByTuner[1]
                connectBtn.text = if (both) "● Dual USB Ready" else "● USB Ready (T${StreamHolder.selectedTuner})"
                connectBtn.background = cardDrawable(theme.ok, theme.ok, 10)
                connectBtn.setTextColor(Color.parseColor("#052E16"))
            }
            usbConnected || StreamHolder.isUsbOpening -> {
                connectBtn.text = "Preparing USB…"
                connectBtn.background = cardDrawable(theme.accent, theme.accent, 10)
                connectBtn.setTextColor(Color.parseColor(theme.onAccent))
            }
            else -> {
                connectBtn.text = "Connect USB"
                connectBtn.background = cardDrawable(theme.accent, theme.accent, 10)
                connectBtn.setTextColor(Color.parseColor(theme.onAccent))
            }
        }

        val layout = AppPrefs.getChannelLayout(this)
        val activeRf = StreamHolder.activeStationRf
        val alertRf = StreamHolder.alertStationRf
        StreamHolder.stations.forEach { st ->
            val btn = stationButtons[st.rfChannel] ?: return@forEach
            val isTv = st.rfChannel == activeRf
            val isAlert = st.rfChannel == alertRf
            val labelText = when (layout) {
                "COMPACT" -> "${st.virtualMajor} ${st.callsign}\nRF ${st.rfChannel}"
                "LIST" -> "${st.virtualMajor}  ${st.callsign} (${st.network})  ·  RF ${st.rfChannel} (${st.centerMHz} MHz)"
                else -> "${st.virtualMajor} ${st.callsign} (${st.network})\nRF ${st.rfChannel} · ${st.centerMHz} MHz"
            }
            when {
                isTv && StreamHolder.isTuning -> {
                    btn.text = if (layout == "COMPACT") "TUNING ${st.virtualMajor}" else "TUNING ${st.virtualMajor} ${st.callsign} [T${StreamHolder.selectedTuner}]"
                    btn.background = cardDrawable(t0Col, t0Col, 10)
                    btn.setTextColor(Color.parseColor("#090C11"))
                }
                isTv && StreamHolder.activeLocked -> {
                    btn.text = if (layout == "LIST") "● T${StreamHolder.selectedTuner}  $labelText" else "● T${StreamHolder.selectedTuner} LIVE\n$labelText"
                    btn.background = cardDrawable(t0Col, t0Col, 10)
                    btn.setTextColor(Color.parseColor("#090C11"))
                }
                isAlert && StreamHolder.alertLocked -> {
                    btn.text = if (layout == "LIST") "● T${StreamHolder.alertTunerIndex}  $labelText" else "● T${StreamHolder.alertTunerIndex} ALERT\n$labelText"
                    btn.background = cardDrawable(t1Col, t1Col, 10)
                    btn.setTextColor(Color.parseColor("#090C11"))
                }
                isTv -> {
                    btn.text = "● $labelText"
                    btn.background = cardDrawable(theme.cardAlt, t0Col, 10, strokePx = dp(2))
                    btn.setTextColor(Color.parseColor(theme.text))
                }
                isAlert -> {
                    btn.text = "● $labelText"
                    btn.background = cardDrawable(theme.cardAlt, t1Col, 10, strokePx = dp(2))
                    btn.setTextColor(Color.parseColor(theme.text))
                }
                else -> {
                    btn.text = labelText
                    btn.background = cardDrawable(theme.card, theme.border, 10)
                    btn.setTextColor(Color.parseColor(theme.text))
                }
            }
        }

        if (selSec) {
            val sub1 = StreamHolder.alertSubchannels.firstOrNull { it.programNumber == StreamHolder.alertSelectedProgramNumber }
            if (::rfView.isInitialized) rfView.text = StreamHolder.alertRfLine
            when {
                StreamHolder.alertLabel.isEmpty() -> {
                    nowPlayingView.text = "[${tunerName(StreamHolder.alertTunerIndex)} · 8081] Tap any station below"
                    nowPlayingView.setTextColor(Color.parseColor(t1Col))
                    openPlayerBtn.text = "Watch T${StreamHolder.alertTunerIndex}"
                    openPlayerBtn.background = cardDrawable(theme.cardAlt, t1Col, 10, strokePx = dp(1))
                    openPlayerBtn.setTextColor(Color.parseColor(theme.text))
                }
                StreamHolder.isAlertTuning -> {
                    nowPlayingView.text = "Tuning T${StreamHolder.alertTunerIndex}: ${StreamHolder.alertLabel}…"
                    nowPlayingView.setTextColor(Color.parseColor(t1Col))
                    openPlayerBtn.text = "Tuning…"
                    openPlayerBtn.background = cardDrawable(theme.cardAlt, theme.border, 10)
                    openPlayerBtn.setTextColor(Color.parseColor(theme.muted))
                }
                StreamHolder.alertLocked -> {
                    val subText = sub1?.displayTitle ?: StreamHolder.alertLabel
                    nowPlayingView.text = "● T${StreamHolder.alertTunerIndex} READY · $subText"
                    nowPlayingView.setTextColor(Color.parseColor(t1Col))
                    openPlayerBtn.text = if (sub1 != null) "▶ Watch T${StreamHolder.alertTunerIndex} ${sub1.displayTitle}" else "▶ Watch T${StreamHolder.alertTunerIndex} (8081)"
                    openPlayerBtn.background = cardDrawable(t1Col, t1Col, 10)
                    openPlayerBtn.setTextColor(Color.parseColor("#090C11"))
                }
                else -> {
                    nowPlayingView.text = "T${StreamHolder.alertTunerIndex}: ${StreamHolder.alertLabel}"
                    nowPlayingView.setTextColor(Color.parseColor(theme.text))
                    openPlayerBtn.text = "Watch T${StreamHolder.alertTunerIndex}"
                    openPlayerBtn.background = cardDrawable(theme.cardAlt, theme.border, 10)
                    openPlayerBtn.setTextColor(Color.parseColor(theme.text))
                }
            }
        } else {
            val sub = StreamHolder.subchannels.firstOrNull { it.programNumber == StreamHolder.selectedProgramNumber }
            val activeMajor = StreamHolder.activeStationMajor
            if (::rfView.isInitialized) rfView.text = StreamHolder.lastRfLine
            if (activeMajor == null) {
                nowPlayingView.text = "[${tunerName(StreamHolder.selectedTuner)} · 8080] Tap any station below"
                nowPlayingView.setTextColor(Color.parseColor(theme.muted))
                openPlayerBtn.text = "Watch Live"
                openPlayerBtn.background = cardDrawable(theme.cardAlt, theme.border, 10)
                openPlayerBtn.setTextColor(Color.parseColor(theme.text))
            } else if (StreamHolder.isTuning) {
                nowPlayingView.text = "Tuning ${StreamHolder.activeLabel}…"
                nowPlayingView.setTextColor(Color.parseColor(theme.accent))
                openPlayerBtn.text = "Tuning…"
                openPlayerBtn.background = cardDrawable(theme.cardAlt, theme.border, 10)
                openPlayerBtn.setTextColor(Color.parseColor(theme.muted))
            } else if (StreamHolder.activeLocked) {
                val subText = sub?.displayTitle ?: StreamHolder.activeLabel
                nowPlayingView.text = "● T${StreamHolder.selectedTuner} READY · $subText"
                nowPlayingView.setTextColor(Color.parseColor(theme.okText))
                openPlayerBtn.text = if (sub != null) "▶ Watch ${sub.displayTitle}" else "▶ Watch Ch $activeMajor"
                openPlayerBtn.background = cardDrawable(theme.ok, theme.ok, 10)
                openPlayerBtn.setTextColor(Color.parseColor("#052E16"))
            } else {
                val lastNote = if (StreamHolder.tuner == null) " (Last used)" else " (Tap to tune)"
                nowPlayingView.text = "Selected: ${StreamHolder.activeLabel}$lastNote"
                nowPlayingView.setTextColor(Color.parseColor(theme.text))
                openPlayerBtn.text = "Watch Live"
                openPlayerBtn.background = cardDrawable(theme.cardAlt, theme.border, 10)
                openPlayerBtn.setTextColor(Color.parseColor(theme.text))
            }
        }
    }

    private fun tryAutoConnectUsb(allowAutoTune: Boolean) {
        if (StreamHolder.tuner != null || StreamHolder.isUsbOpening) return
        val dev = usbManager.deviceList.values.firstOrNull {
            it.vendorId == 0x2040 && (it.productId == 0x826D || it.productId == 0x026D)
        } ?: return
        if (usbManager.hasPermission(dev)) {
            openAndAutoPrepare(dev, allowAutoTune = allowAutoTune)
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
            openAndAutoPrepare(dev, allowAutoTune = false)
        } else {
            val pi = PendingIntent.getBroadcast(
                this,
                0,
                Intent(ACTION_USB_PERMISSION).setPackage(packageName),
                PendingIntent.FLAG_MUTABLE
            )
            usbManager.requestPermission(dev, pi)
            setStatus("Tap OK on the USB popup…")
        }
    }

    private fun openAndAutoPrepare(dev: UsbDevice, allowAutoTune: Boolean) {
        if (StreamHolder.isUsbOpening) return
        StreamHolder.isUsbOpening = true
        updateSelectionUi()
        val conn = usbManager.openDevice(dev) ?: run {
            StreamHolder.isUsbOpening = false
            updateSelectionUi()
            setStatus("Failed to open USB device.")
            return
        }
        StreamHolder.activeConn = conn
        val t = DualHdTuner(dev, conn)
        StreamHolder.tuner = t
        val tunerIdx = StreamHolder.selectedTuner
        val fw = StreamHolder.fwBytes

        thread {
            try {
                setStatus("Initializing WinTV-dualHD…")
                t.initBridge()
                val chip = t.readReg(0x0A)
                if (fw != null) {
                    if (!StreamHolder.fwReadyByTuner[tunerIdx]) {
                        setStatus("Auto-flashing ${tunerName(tunerIdx)} firmware…")
                        val rev = t.flashSi2157Firmware(tunerIdx, fw) { d, tot ->
                            setStatus("Flashing T$tunerIdx FW $d/$tot…")
                        }
                        StreamHolder.fwReadyByTuner[tunerIdx] = true
                        setStatus("T$tunerIdx ready · EM28xx 0x${chip.toString(16).uppercase()} · FW $rev")
                    }
                    val alertIdx = StreamHolder.alertTunerIndex
                    if (AppPrefs.isDevModeEnabled(applicationContext) && AppPrefs.getDualPbsAutoMonitor(applicationContext) && !StreamHolder.fwReadyByTuner[alertIdx]) {
                        setStatus("Auto-flashing ${tunerName(alertIdx)} for PBS alerts…")
                        t.flashSi2157Firmware(alertIdx, fw) { d, tot ->
                            setStatus("Flashing T$alertIdx FW $d/$tot…")
                        }
                        StreamHolder.fwReadyByTuner[alertIdx] = true
                    }
                    setStatus("DualHD ready · EM28xx 0x${chip.toString(16).uppercase()}")
                } else {
                    setStatus("USB connected — tap the firmware notice or Settings to load dvb-tuner-si2157-a30-01.fw.")
                }
            } catch (e: Exception) {
                setStatus("Init error: ${e.message}")
            } finally {
                StreamHolder.isUsbOpening = false
                updateSelectionUi()
            }

            if (AppPrefs.getDualPbsAutoMonitor(applicationContext) && StreamHolder.fwReadyByTuner[StreamHolder.alertTunerIndex]) {
                runOnUiThread { maybeAutoTunePbsForAlerts() }
            }
            if (StreamHolder.activeTab == "EAS" && !AppPrefs.getDualPbsAutoMonitor(applicationContext) && AppPrefs.getAlertRadioAutoPbs(applicationContext) && StreamHolder.fwReady) {
                runOnUiThread { maybeAutoTunePbsForAlerts() }
            } else if (allowAutoTune && AppPrefs.getAutoTuneOnAttach(applicationContext) && StreamHolder.fwReady) {
                val lastRf = AppPrefs.getLastChannelRf(applicationContext)
                val lastSt = StreamHolder.stations.firstOrNull { it.rfChannel == lastRf }
                if (lastSt != null) {
                    runOnUiThread { tuneAndStream(lastSt) }
                }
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
            if (bytes.isEmpty() || bytes.size % 17 != 0) {
                setStatus("Invalid firmware (${bytes.size}B). Pick $FW_NAME.")
                return
            }
            StreamHolder.fwBytes = bytes
            StreamHolder.fwSource = "Cached FW ready (${bytes.size}B)"
            File(filesDir, FW_NAME).writeBytes(bytes)
            updateSelectionUi()
            setStatus("Firmware cached (${bytes.size}B) — ready to use!")
        } else if (requestCode == REQ_SAVE_WARN_BIN && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            val bytes = activeWarnServer().getWarnRecordingBytes()
            if (bytes.isNotEmpty()) {
                try {
                    contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                    setStatus("Saved ${bytes.size} bytes of PID 911 raw TS packets!")
                } catch (e: Exception) {
                    setStatus("Save error: ${e.message}")
                }
            }
        }
    }

    private fun tuneAndStream(st: KnoxvilleStation) {
        val t = StreamHolder.tuner ?: run { setStatus("Tap Connect USB first."); return }
        val conn = StreamHolder.activeConn ?: return
        if (StreamHolder.isTuning || StreamHolder.isScanning) {
            setStatus("Switching channel — one moment…")
            return
        }
        val label = "${st.virtualMajor} ${st.callsign} (${st.network}) · RF ${st.rfChannel}"
        StreamHolder.activeStationMajor = st.virtualMajor
        StreamHolder.activeStationRf = st.rfChannel
        StreamHolder.activeLabel = label
        StreamHolder.activeLocked = false
        StreamHolder.subchannels = emptyList()
        StreamHolder.selectedProgramNumber = null
        StreamHolder.isTuning = true
        AppPrefs.saveLastChannel(this, st.virtualMajor, st.rfChannel)
        rebuildSubchannelChips()
        updateSelectionUi()

        val fw = StreamHolder.fwBytes
        val tunerIdx = StreamHolder.selectedTuner
        thread {
            try {
                StreamHolder.liveServer.stop()

                if (!StreamHolder.fwReady && fw != null) {
                    setStatus("Auto-flashing Si2157…")
                    t.flashSi2157Firmware(tunerIdx, fw) { d, tot ->
                        setStatus("Flashing firmware $d/$tot…")
                    }
                    StreamHolder.fwReady = true
                }

                setStatus("Tuning $label…")
                val report = t.tuneAtsc(tunerIdx, st.centerHz)
                val locked = report.demod.locked
                val lockTxt = if (locked) "LOCKED" else "No Lock"
                StreamHolder.activeLocked = locked
                StreamHolder.isTuning = false
                StreamHolder.lastRfLine = "RSSI ${report.rssiDbm} dBm · $lockTxt · SNR %.1f dB".format(report.demod.snrDb)
                runOnUiThread { if (::rfView.isInitialized) rfView.text = StreamHolder.lastRfLine }
                updateSelectionUi()

                val pair = t.findBulkInEndpoint(tunerIdx)
                if (pair == null) {
                    setStatus("Bulk IN endpoint not found for Tuner $tunerIdx.")
                    return@thread
                }
                t.ensureClaimed(pair.first)

                LiveStreamService.start(applicationContext, label)

                StreamHolder.liveServer.start(
                    tuner = t,
                    tunerIndex = tunerIdx,
                    epIn = pair.second,
                    conn = conn,
                    stationTitle = label,
                    onStatus = { msg -> setStatus(msg) },
                    onStats = { s ->
                        val syncStr = if (s.syncLocked) "SYNC" else "NO SYNC"
                        val pStr = if (s.clientConnected) "PLAYING" else "idle"
                        val line = "%.2f MB/s · %s · resync %d · %s".format(s.mbPerSec, syncStr, s.resyncCount, pStr)
                        StreamHolder.lastStatsLine = line
                        StreamHolder.onStatsListener?.invoke(line)
                    },
                    onSubchannels = { list ->
                        StreamHolder.subchannels = list
                        if (StreamHolder.selectedProgramNumber == null && list.isNotEmpty()) {
                            StreamHolder.selectedProgramNumber = list.first().programNumber
                        }
                        StreamHolder.onSubchannelsListener?.invoke()
                        updateSelectionUi()
                    },
                    onEasAlert = { alert -> handleIncomingEasAlert(alert) },
                    onEpgBatch = { batch ->
                        val count = EpgStore.mergeEvents(applicationContext, batch)
                        StreamHolder.onEpgListener?.invoke(count)
                    },
                    onWarnUpdate = { st ->
                        if (activeWarnServer() === StreamHolder.liveServer) {
                            StreamHolder.onWarnListener?.invoke(st)
                        }
                    },
                    preferBulkTransfer = false
                )
                StreamHolder.liveServer.setWarnRecording(StreamHolder.warnRecordDesired)
                setStatus("$label · $lockTxt — pick a subchannel or tap Watch!")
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

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun screenWidthDp(): Int {
        val cfgW = resources.configuration.screenWidthDp
        if (cfgW > 0) return cfgW
        return (resources.displayMetrics.widthPixels / resources.displayMetrics.density).toInt()
    }

    private fun isCompactScreen(): Boolean = screenWidthDp() < 360
    private fun isLargeScreen(): Boolean = screenWidthDp() >= 600

    private fun uiScale(): Float {
        val w = screenWidthDp()
        return when {
            w <= 320 -> 0.84f
            w < 360 -> 0.92f
            w >= 840 -> 1.12f
            w >= 600 -> 1.06f
            else -> 1.0f
        }
    }

    private fun sp(v: Float): Float = v * uiScale()

    private fun mapHeightPx(): Int {
        val w = screenWidthDp()
        return dp(when {
            w >= 840 -> 280
            w >= 600 -> 240
            w < 360 -> 165
            else -> 200
        })
    }

    private fun applyResponsiveRootSizing() {
        val root = rootContentRef ?: return
        val w = screenWidthDp()
        val lp = root.layoutParams as? FrameLayout.LayoutParams
        if (lp != null) {
            lp.width = if (w >= 760) dp(740) else ViewGroup.LayoutParams.MATCH_PARENT
            lp.gravity = Gravity.CENTER_HORIZONTAL
            root.layoutParams = lp
        }
        val hPad = if (isCompactScreen()) 10 else if (isLargeScreen()) 20 else 14
        root.setPadding(dp(hPad), dp(if (isCompactScreen()) 10 else 14), dp(hPad), dp(22))
    }

    private fun cardDrawable(fillHex: String, borderHex: String, radiusDp: Int, strokePx: Int = 1): GradientDrawable =
        GradientDrawable().apply {
            setColor(Color.parseColor(fillHex))
            cornerRadius = dp(radiusDp).toFloat()
            setStroke(strokePx, Color.parseColor(borderHex))
        }

    private fun makeSmallInput(hintText: String, type: Int) = EditText(this).apply {
        hint = hintText
        inputType = type
        textSize = sp(12f)
        setHintTextColor(Color.parseColor(theme.muted))
        setTextColor(Color.parseColor(theme.text))
        background = cardDrawable(theme.bg, theme.border, 8)
        setPadding(dp(if (isCompactScreen()) 6 else 8), dp(7), dp(if (isCompactScreen()) 6 else 8), dp(7))
        minHeight = dp(38)
        setSingleLine(true)
    }

    private fun makeButton(label: String, bg: String, fg: String, bordered: Boolean = false, onClick: () -> Unit) =
        Button(this).apply {
            text = label
            isAllCaps = false
            textSize = sp(12f)
            minWidth = 0
            minimumWidth = 0
            minHeight = dp(if (isCompactScreen()) 36 else 40)
            minimumHeight = dp(if (isCompactScreen()) 36 else 40)
            setTextColor(Color.parseColor(fg))
            background = cardDrawable(bg, if (bordered) theme.border else bg, 10)
            setPadding(dp(if (isCompactScreen()) 8 else 12), dp(if (isCompactScreen()) 7 else 10), dp(if (isCompactScreen()) 8 else 12), dp(if (isCompactScreen()) 7 else 10))
            setOnClickListener { onClick() }
        }

    private fun row() = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    private fun weight1() = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
        setMargins(dp(3), 0, dp(3), 0)
    }

    private fun space(dpVal: Int) = TextView(this).apply { height = dp(dpVal) }
}
