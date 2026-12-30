package com.dualhdlab.live

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class KnoxvilleStation(
    val virtualMajor: Int,
    val callsign: String,
    val network: String,
    val rfChannel: Int,
    val centerMHz: Int
) {
    val centerHz: Long get() = centerMHz.toLong() * 1_000_000L
}

object AtscChannelPlan {
    /** Exact FCC ATSC 1.0 6 MHz channel center frequency (RF 2–36) */
    fun rfToCenterMHz(rf: Int): Int? = when (rf) {
        in 2..4 -> 57 + (rf - 2) * 6
        5 -> 79
        6 -> 85
        in 7..13 -> 177 + (rf - 7) * 6
        in 14..36 -> 473 + (rf - 14) * 6
        else -> null
    }
}

object AppPrefs {
    private const val PREFS = "dualhd_prefs"
    private const val KEY_THEME = "theme_id"
    private const val KEY_PLAYER_PKG = "player_pkg"
    private const val KEY_LEAD_IN = "lead_in_sec"
    private const val KEY_AUTO_TUNE = "auto_tune_attach"
    private const val KEY_LAST_RF = "last_rf"
    private const val KEY_LAST_MAJOR = "last_major"
    private const val KEY_EAS_LOG = "eas_log_v1"

    fun getTheme(ctx: Context): String =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_THEME, "obsidian") ?: "obsidian"

    fun setTheme(ctx: Context, id: String) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_THEME, id).apply()
    }

    /** "" = VLC default, "ASK" = system chooser, or explicit package name */
    fun getPlayerPkg(ctx: Context): String =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_PLAYER_PKG, "") ?: ""

    fun setPlayerPkg(ctx: Context, pkg: String) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_PLAYER_PKG, pkg).apply()
    }

    fun getLeadInSeconds(ctx: Context): Int =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_LEAD_IN, 5).coerceIn(1, 5)

    fun setLeadInSeconds(ctx: Context, sec: Int) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_LEAD_IN, sec.coerceIn(1, 5)).apply()
    }

    fun getAutoTuneOnAttach(ctx: Context): Boolean =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_AUTO_TUNE, false)

    fun setAutoTuneOnAttach(ctx: Context, enabled: Boolean) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_AUTO_TUNE, enabled).apply()
    }

    fun getNotifyLinkTests(ctx: Context): Boolean =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("notify_link_tests", false)

    fun setNotifyLinkTests(ctx: Context, enabled: Boolean) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("notify_link_tests", enabled).apply()
    }

    fun getAlertRadioAutoPbs(ctx: Context): Boolean =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("alert_radio_auto_pbs", false)

    fun setAlertRadioAutoPbs(ctx: Context, enabled: Boolean) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("alert_radio_auto_pbs", enabled).apply()
    }

    fun getShowTestsOnMap(ctx: Context): Boolean =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("show_tests_on_map", true)

    fun setShowTestsOnMap(ctx: Context, enabled: Boolean) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("show_tests_on_map", enabled).apply()
    }

    fun getDualPbsAutoMonitor(ctx: Context): Boolean =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("dual_pbs_auto_monitor", false)

    fun setDualPbsAutoMonitor(ctx: Context, enabled: Boolean) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("dual_pbs_auto_monitor", enabled).apply()
    }

    fun isDevModeEnabled(ctx: Context): Boolean =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("dev_t1_debug_enabled", false)

    fun setDevModeEnabled(ctx: Context, enabled: Boolean) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("dev_t1_debug_enabled", enabled).apply()
    }

    fun hasSeenWelcome(ctx: Context): Boolean =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("seen_welcome_v1", false)

    fun setHasSeenWelcome(ctx: Context, seen: Boolean) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("seen_welcome_v1", seen).apply()
    }

    fun getSkipEjectConfirm(ctx: Context): Boolean =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("skip_eject_confirm", false)

    fun setSkipEjectConfirm(ctx: Context, skip: Boolean) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("skip_eject_confirm", skip).apply()
    }

    /** "GRID" (2-col), "LIST" (1-col rows), or "COMPACT" (3-col dense) */
    fun getChannelLayout(ctx: Context): String =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("channel_layout", "GRID") ?: "GRID"

    fun setChannelLayout(ctx: Context, layout: String) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("channel_layout", layout).apply()
    }

    fun getT1Mpeg70(ctx: Context): Int =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt("t1_mpeg_70_v2", -1)

    fun getT1Mpeg71(ctx: Context): Int =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt("t1_mpeg_71_v2", -1)

    fun getT1PktSize(ctx: Context): Int =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt("t1_ts_pkt_size_v2", -1)

    fun setT1MpegConfig(ctx: Context, reg70: Int, reg71: Int, pktSize: Int) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putInt("t1_mpeg_70_v2", reg70)
            .putInt("t1_mpeg_71_v2", reg71)
            .putInt("t1_ts_pkt_size_v2", pktSize)
            .apply()
    }

    fun getT1BridgeR5c(ctx: Context): Int = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt("t1_bridge_r5c_v1", -1)
    fun getT1BridgeR5f(ctx: Context): Int = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt("t1_bridge_r5f_v1", -1)
    fun getT1BridgeR50(ctx: Context): Int = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt("t1_bridge_r50_v1", -1)
    fun getT1BridgeR0d(ctx: Context): Int = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt("t1_bridge_r0d_v1", -1)

    fun setT1BridgeConfig(ctx: Context, r5c: Int, r5f: Int, r50: Int, r0d: Int) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putInt("t1_bridge_r5c_v1", r5c)
            .putInt("t1_bridge_r5f_v1", r5f)
            .putInt("t1_bridge_r50_v1", r50)
            .putInt("t1_bridge_r0d_v1", r0d)
            .apply()
    }

    fun getT1CustomEm(ctx: Context): String =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("t1_custom_em_v1", "") ?: ""

    fun getT1CustomLg(ctx: Context): String =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("t1_custom_lg_v1", "") ?: ""

    fun getT1UseAlt1(ctx: Context): Boolean =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("t1_use_alt1_v1", false)

    fun setT1CustomOverrides(ctx: Context, emSpec: String, lgSpec: String, useAlt1: Boolean) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("t1_custom_em_v1", emSpec.trim())
            .putString("t1_custom_lg_v1", lgSpec.trim())
            .putBoolean("t1_use_alt1_v1", useAlt1)
            .apply()
    }

    fun clearT1CustomOverrides(ctx: Context) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .remove("t1_custom_em_v1")
            .remove("t1_custom_lg_v1")
            .remove("t1_use_alt1_v1")
            .remove("t1_bridge_r5c_v1")
            .remove("t1_bridge_r5f_v1")
            .remove("t1_bridge_r50_v1")
            .remove("t1_bridge_r0d_v1")
            .remove("t1_mpeg_70_v2")
            .remove("t1_mpeg_71_v2")
            .remove("t1_ts_pkt_size_v2")
            .apply()
    }

    fun parseRegPairs(raw: String): List<Pair<Int, Int>> {
        if (raw.isBlank()) return emptyList()
        val out = ArrayList<Pair<Int, Int>>()
        raw.split(",", ";", " ", "\n").forEach { token ->
            val t = token.trim()
            if (t.contains("=")) {
                val parts = t.split("=", limit = 2)
                val k = parts[0].trim().removePrefix("0x").removePrefix("0X").toIntOrNull(16)
                val v = parts[1].trim().removePrefix("0x").removePrefix("0X").toIntOrNull(16)
                if (k != null && v != null && k in 0..0xFFFF && v in 0..0xFF) {
                    out.add(k to v)
                }
            }
        }
        return out
    }

    fun saveLastChannel(ctx: Context, major: Int, rf: Int) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putInt(KEY_LAST_MAJOR, major)
            .putInt(KEY_LAST_RF, rf)
            .apply()
    }

    fun getLastChannelRf(ctx: Context): Int =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_LAST_RF, -1)

    fun getLastChannelMajor(ctx: Context): Int =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_LAST_MAJOR, -1)

    fun loadEasLog(ctx: Context): List<String> {
        val raw = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_EAS_LOG, "") ?: ""
        return raw.lineSequence().filter { it.isNotBlank() }.toList()
    }

    fun appendEasLog(ctx: Context, entry: String) {
        val current = loadEasLog(ctx)
        val clean = entry.replace("\n", " ").take(240)
        val next = (listOf(clean) + current).take(25).joinToString("\n")
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_EAS_LOG, next).apply()
    }

    fun clearEasLog(ctx: Context) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY_EAS_LOG).apply()
    }
}

data class EpgEvent(
    val sourceId: Int,
    val eventId: Int,
    val channelLabel: String,
    val startTimeMs: Long,
    val durationSec: Int,
    val title: String,
    val description: String = ""
) {
    val endTimeMs: Long get() = startTimeMs + durationSec.toLong() * 1000L
}

object EpgStore {
    private const val FILE_NAME = "epg_cache.json"
    private const val MAX_CHANNELS = 120
    private const val MAX_EVENTS_PER_CHANNEL = 8

    @Synchronized
    fun loadAll(ctx: Context): LinkedHashMap<String, List<EpgEvent>> {
        val out = LinkedHashMap<String, List<EpgEvent>>()
        val f = File(ctx.filesDir, FILE_NAME)
        if (!f.exists()) return out
        try {
            val root = JSONObject(f.readText())
            val keys = root.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val arr = root.optJSONArray(k) ?: continue
                val list = ArrayList<EpgEvent>(arr.length())
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    list.add(
                        EpgEvent(
                            sourceId = o.optInt("sid", 0),
                            eventId = o.optInt("eid", 0),
                            channelLabel = o.optString("ch", k),
                            startTimeMs = o.optLong("start", 0L),
                            durationSec = o.optInt("dur", 0),
                            title = o.optString("title", ""),
                            description = o.optString("desc", "")
                        )
                    )
                }
                if (list.isNotEmpty()) out[k] = list.sortedBy { it.startTimeMs }
            }
        } catch (_: Exception) {}
        return out
    }

    @Synchronized
    fun mergeEvents(ctx: Context, incoming: List<EpgEvent>): Int {
        if (incoming.isEmpty()) return 0
        val nowMs = System.currentTimeMillis()
        val map = loadAll(ctx)
        var touched = 0
        incoming.forEach { ev ->
            if (ev.channelLabel.isBlank() || ev.title.isBlank()) return@forEach
            val existing = map[ev.channelLabel]?.toMutableList() ?: ArrayList()
            val idx = existing.indexOfFirst { it.eventId == ev.eventId || it.startTimeMs == ev.startTimeMs }
            if (idx >= 0) {
                val old = existing[idx]
                val mergedDesc = ev.description.ifBlank { old.description }
                existing[idx] = ev.copy(description = mergedDesc)
            } else {
                existing.add(ev)
            }
            val cleaned = existing
                .filter { it.endTimeMs > nowMs - 10 * 60_000L }
                .sortedBy { it.startTimeMs }
                .take(MAX_EVENTS_PER_CHANNEL)
            if (cleaned.isNotEmpty()) {
                map[ev.channelLabel] = cleaned
                touched++
            }
        }
        if (touched > 0) saveAll(ctx, map)
        return map.size
    }

    @Synchronized
    private fun saveAll(ctx: Context, map: Map<String, List<EpgEvent>>) {
        try {
            val root = JSONObject()
            map.entries.sortedBy { it.key }.take(MAX_CHANNELS).forEach { (ch, list) ->
                val arr = JSONArray()
                list.forEach { ev ->
                    val o = JSONObject()
                    o.put("sid", ev.sourceId)
                    o.put("eid", ev.eventId)
                    o.put("ch", ev.channelLabel)
                    o.put("start", ev.startTimeMs)
                    o.put("dur", ev.durationSec)
                    o.put("title", ev.title)
                    o.put("desc", ev.description)
                    arr.put(o)
                }
                root.put(ch, arr)
            }
            File(ctx.filesDir, FILE_NAME).writeText(root.toString())
        } catch (_: Exception) {}
    }

    @Synchronized
    fun clear(ctx: Context) {
        try { File(ctx.filesDir, FILE_NAME).delete() } catch (_: Exception) {}
    }
}

object KnoxvilleStations {
    private const val PREFS_NAME = "dualhd_channels"
    private const val KEY_LIST = "stations_v2"
    private const val KEY_AREA = "area_label"

    /**
     * Active stations for Knoxville, TN (Market #65) from RabbitEars print_market&mktid=72.
     * Excludes 3 off-air/inactive rows (WWWB-LD 3, WJDP-LD 11, W20FG-D 31).
     */
    val ALL = listOf(
        KnoxvilleStation(2, "WETP", "PBS", 24, 533),
        KnoxvilleStation(6, "WATE", "ABC", 26, 545),
        KnoxvilleStation(7, "WKNX", "IND", 7, 177),
        KnoxvilleStation(8, "WVLT", "CBS", 34, 593),
        KnoxvilleStation(10, "WBIR", "NBC", 10, 195),
        KnoxvilleStation(15, "WKOP", "PBS", 29, 563),
        KnoxvilleStation(19, "W19FF-D", "IND", 19, 503),
        KnoxvilleStation(20, "WBXX", "CW/TLM", 31, 575),
        KnoxvilleStation(24, "WDTT-LD", "Daystar", 17, 491),
        KnoxvilleStation(28, "WEZK-LD", "REL", 16, 485),
        KnoxvilleStation(30, "W30EG-D", "HSN", 30, 569),
        KnoxvilleStation(34, "WKXT-LD", "DN", 33, 587),
        KnoxvilleStation(43, "WTNZ", "FOX", 15, 479),
        KnoxvilleStation(48, "WVLR", "CTN", 36, 605),
        KnoxvilleStation(54, "WPXK", "ION", 18, 497)
    )

    fun loadAreaLabel(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_AREA, null) ?: ""
    }

    fun saveAreaLabel(context: Context, label: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_AREA, label).apply()
    }

    fun load(context: Context): List<KnoxvilleStation> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_LIST, null) ?: return emptyList()
        if (raw.isBlank()) return emptyList()
        return raw.lineSequence()
            .mapNotNull { line ->
                val p = line.split("|")
                if (p.size != 5) return@mapNotNull null
                val maj = p[0].toIntOrNull() ?: return@mapNotNull null
                val rf = p[3].toIntOrNull() ?: return@mapNotNull null
                val mhz = p[4].toIntOrNull() ?: AtscChannelPlan.rfToCenterMHz(rf) ?: return@mapNotNull null
                KnoxvilleStation(maj, p[1], p[2], rf, mhz)
            }
            .toList()
    }

    fun save(context: Context, list: List<KnoxvilleStation>) {
        val encoded = list.joinToString("\n") {
            "${it.virtualMajor}|${it.callsign.replace("|", "")}|${it.network.replace("|", "")}|${it.rfChannel}|${it.centerMHz}"
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_LIST, encoded).apply()
    }

    fun clearAll(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().remove(KEY_LIST).remove(KEY_AREA).apply()
    }

    fun isEastTnZip(input: String): Boolean {
        val z = input.trim()
        return z.length == 5 && z.all { it.isDigit() } &&
            (z.startsWith("377") || z.startsWith("378") || z.startsWith("379"))
    }

    fun resetToKnoxville(context: Context, areaLabel: String = "Knoxville, TN (Mkt #65)"): List<KnoxvilleStation> {
        save(context, ALL)
        saveAreaLabel(context, areaLabel)
        return ALL
    }

    /**
     * Explicit lookup syntax:
     * - v26 / V26 / v26.1 -> virtual channel only
     * - rf6 / RF6 / p6 / ch6 -> physical RF channel only (falls back to direct FCC RF 2–36)
     * - 43 or 43.1 -> virtual match first, then RF match, then direct FCC RF 2–36
     * - WTNZ / FOX / WATE -> callsign or network match
     */
    fun lookup(input: String, stations: List<KnoxvilleStation>): KnoxvilleStation? {
        val cleaned = input.trim().uppercase()
        if (cleaned.isEmpty()) return null

        val virtMatch = Regex("^V\\s*(\\d+)(?:\\.\\d+)?$").matchEntire(cleaned)
        if (virtMatch != null) {
            val major = virtMatch.groupValues[1].toIntOrNull() ?: return null
            return stations.firstOrNull { it.virtualMajor == major }
        }

        val rfMatch = Regex("^(?:RF|CH|P)\\s*(\\d+)$").matchEntire(cleaned)
        if (rfMatch != null) {
            val rf = rfMatch.groupValues[1].toIntOrNull() ?: return null
            val saved = stations.firstOrNull { it.rfChannel == rf }
            if (saved != null) return saved
            val mhz = AtscChannelPlan.rfToCenterMHz(rf) ?: return null
            return KnoxvilleStation(rf, "RF $rf", "Direct", rf, mhz)
        }

        val numMatch = Regex("^(\\d+)(?:\\.\\d+)?$").matchEntire(cleaned)
        if (numMatch != null) {
            val num = numMatch.groupValues[1].toIntOrNull() ?: return null
            val savedVirt = stations.firstOrNull { it.virtualMajor == num }
            if (savedVirt != null) return savedVirt
            val savedRf = stations.firstOrNull { it.rfChannel == num }
            if (savedRf != null) return savedRf
            val mhz = AtscChannelPlan.rfToCenterMHz(num) ?: return null
            return KnoxvilleStation(num, "RF $num", "Direct", num, mhz)
        }

        return stations.firstOrNull {
            it.callsign.uppercase().contains(cleaned) || it.network.uppercase().contains(cleaned)
        }
    }
}
