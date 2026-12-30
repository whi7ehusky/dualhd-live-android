package com.dualhdlab.live

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

object UsGeoLookup {
    // Approximate geographic centroids (lat, lon) for all 50 states, DC, and major territories
    val STATE_COORDS: Map<String, Pair<Double, Double>> = mapOf(
        "AL" to (32.78 to -86.83), "AK" to (64.20 to -152.49), "AZ" to (34.27 to -111.66),
        "AR" to (34.89 to -92.44), "CA" to (37.18 to -119.47), "CO" to (38.99 to -105.55),
        "CT" to (41.62 to -72.73), "DE" to (38.99 to -75.51), "FL" to (28.63 to -82.45),
        "GA" to (32.64 to -83.44), "HI" to (20.80 to -156.33), "ID" to (44.35 to -114.61),
        "IL" to (40.04 to -89.20), "IN" to (39.89 to -86.28), "IA" to (42.08 to -93.50),
        "KS" to (38.49 to -98.38), "KY" to (37.53 to -85.30), "LA" to (31.07 to -91.99),
        "ME" to (45.37 to -69.24), "MD" to (39.06 to -76.79), "MA" to (42.26 to -71.81),
        "MI" to (44.35 to -85.41), "MN" to (46.28 to -94.31), "MS" to (32.74 to -89.67),
        "MO" to (38.36 to -92.46), "MT" to (47.05 to -109.63), "NE" to (41.54 to -99.80),
        "NV" to (39.33 to -116.63), "NH" to (43.68 to -71.58), "NJ" to (40.19 to -74.67),
        "NM" to (34.41 to -106.11), "NY" to (42.95 to -75.53), "NC" to (35.56 to -79.39),
        "ND" to (47.45 to -100.47), "OH" to (40.29 to -82.79), "OK" to (35.59 to -97.49),
        "OR" to (43.93 to -120.56), "PA" to (40.88 to -77.80), "RI" to (41.68 to -71.56),
        "SC" to (33.92 to -80.90), "SD" to (44.44 to -100.23), "TN" to (35.86 to -86.35),
        "TX" to (31.48 to -99.33), "UT" to (39.31 to -111.67), "VT" to (44.07 to -72.67),
        "VA" to (37.52 to -78.85), "WA" to (47.38 to -120.45), "WV" to (38.64 to -80.62),
        "WI" to (44.62 to -89.99), "WY" to (43.00 to -107.55), "DC" to (38.91 to -77.04),
        "PR" to (18.22 to -66.59), "GU" to (13.44 to 144.79), "VI" to (18.34 to -64.90)
    )

    private val FIPS_TO_STATE: Map<String, String> = mapOf(
        "01" to "AL", "02" to "AK", "04" to "AZ", "05" to "AR", "06" to "CA",
        "08" to "CO", "09" to "CT", "10" to "DE", "11" to "DC", "12" to "FL",
        "13" to "GA", "15" to "HI", "16" to "ID", "17" to "IL", "18" to "IN",
        "19" to "IA", "20" to "KS", "21" to "KY", "22" to "LA", "23" to "ME",
        "24" to "MD", "25" to "MA", "26" to "MI", "27" to "MN", "28" to "MS",
        "29" to "MO", "30" to "MT", "31" to "NE", "32" to "NV", "33" to "NH",
        "34" to "NJ", "35" to "NM", "36" to "NY", "37" to "NC", "38" to "ND",
        "39" to "OH", "40" to "OK", "41" to "OR", "42" to "PA", "44" to "RI",
        "45" to "SC", "46" to "SD", "47" to "TN", "48" to "TX", "49" to "UT",
        "50" to "VT", "51" to "VA", "53" to "WA", "54" to "WV", "55" to "WI",
        "56" to "WY", "72" to "PR"
    )

    private val NAME_TO_STATE: Map<String, String> = mapOf(
        "alabama" to "AL", "alaska" to "AK", "arizona" to "AZ", "arkansas" to "AR",
        "california" to "CA", "colorado" to "CO", "connecticut" to "CT", "delaware" to "DE",
        "florida" to "FL", "georgia" to "GA", "hawaii" to "HI", "idaho" to "ID",
        "illinois" to "IL", "indiana" to "IN", "iowa" to "IA", "kansas" to "KS",
        "kentucky" to "KY", "louisiana" to "LA", "maine" to "ME", "maryland" to "MD",
        "massachusetts" to "MA", "michigan" to "MI", "minnesota" to "MN", "mississippi" to "MS",
        "missouri" to "MO", "montana" to "MT", "nebraska" to "NE", "nevada" to "NV",
        "new hampshire" to "NH", "new jersey" to "NJ", "new mexico" to "NM", "new york" to "NY",
        "north carolina" to "NC", "north dakota" to "ND", "ohio" to "OH", "oklahoma" to "OK",
        "oregon" to "OR", "pennsylvania" to "PA", "rhode island" to "RI", "south carolina" to "SC",
        "south dakota" to "SD", "tennessee" to "TN", "texas" to "TX", "utah" to "UT",
        "vermont" to "VT", "virginia" to "VA", "washington" to "WA", "west virginia" to "WV",
        "wisconsin" to "WI", "wyoming" to "WY", "district of columbia" to "DC",
        "puerto rico" to "PR"
    )

    fun resolve(alert: EasAlert): Pair<Double, Double>? {
        // 1. Exact polygon centroid
        if (alert.polygon.isNotBlank()) {
            val pts = parseLatLonPairs(alert.polygon)
            if (pts.isNotEmpty()) {
                val avgLat = pts.map { it.first }.average()
                val avgLon = pts.map { it.second }.average()
                if (avgLat in 15.0..72.0 && avgLon in -172.0..-60.0) {
                    return avgLat to avgLon
                }
            }
        }
        // 2. Exact circle center
        if (alert.circle.isNotBlank()) {
            val pts = parseLatLonPairs(alert.circle)
            if (pts.isNotEmpty()) {
                val pt = pts.first()
                if (pt.first in 15.0..72.0 && pt.second in -172.0..-60.0) return pt
            }
        }
        // 3. FIPS / SAME code lookup
        if (alert.geocode.isNotBlank()) {
            val codeMatch = Regex("""\b0?(\d{5})\b""").find(alert.geocode)
            if (codeMatch != null) {
                val st = FIPS_TO_STATE[codeMatch.groupValues[1].take(2)]
                if (st != null) return jitter(STATE_COORDS[st]!!, alert.eventId)
            }
            val twoDigit = Regex("""\b(\d{2})\b""").find(alert.geocode)
            if (twoDigit != null) {
                val st = FIPS_TO_STATE[twoDigit.groupValues[1]]
                if (st != null) return jitter(STATE_COORDS[st]!!, alert.eventId)
            }
        }
        // 4. Area description & warning text full state name or postal code match
        val haystack = listOf(alert.area, alert.allFields["CMAC_area_description"] ?: "").joinToString(" ")
        if (haystack.isNotBlank()) {
            val lower = haystack.lowercase()
            for ((name, abbr) in NAME_TO_STATE) {
                if (Regex("""\b${Regex.escape(name)}\b""").containsMatchIn(lower)) {
                    return jitter(STATE_COORDS[abbr]!!, alert.eventId)
                }
            }
            // Match uppercase 2-letter postal abbreviations (e.g. ", TN" or " TX")
            for (m in Regex("""(?:,\s*|\b)([A-Z]{2})(?=\b|\s|$)""").findAll(haystack)) {
                val abbr = m.groupValues[1]
                val coord = STATE_COORDS[abbr]
                if (coord != null) return jitter(coord, alert.eventId)
            }
        }
        return null
    }

    private fun parseLatLonPairs(raw: String): List<Pair<Double, Double>> {
        val out = ArrayList<Pair<Double, Double>>()
        for (m in Regex("""(-?\d{1,3}(?:\.\d+)?)\s*,\s*(-?\d{1,3}(?:\.\d+)?)""").findAll(raw)) {
            val lat = m.groupValues[1].toDoubleOrNull() ?: continue
            val lon = m.groupValues[2].toDoubleOrNull() ?: continue
            if (lat in -90.0..90.0 && lon in -180.0..180.0) out.add(lat to lon)
        }
        return out
    }

    private fun jitter(base: Pair<Double, Double>, seed: Int): Pair<Double, Double> {
        val angle = ((seed and 0xFF) / 255.0) * Math.PI * 2.0
        val r = 0.25 + (((seed ushr 8) and 0x0F) / 15.0) * 0.45
        return (base.first + sin(angle) * r * 0.7) to (base.second + cos(angle) * r)
    }
}

class UsAlertMapView(context: Context) : View(context) {
    private data class ProjectedPin(
        val alert: EasAlert,
        val x: Float,
        val y: Float
    )

    // Simplified contiguous US coastline (lat, lon)
    private val lower48 = listOf(
        48.99 to -123.0, 48.2 to -124.7, 46.2 to -124.1, 43.3 to -124.4, 41.9 to -124.2,
        39.5 to -123.8, 37.8 to -122.5, 35.2 to -120.9, 34.4 to -120.5, 33.9 to -118.4,
        32.55 to -117.1, 32.5 to -114.8, 31.3 to -111.1, 31.3 to -108.2, 31.8 to -106.5,
        29.8 to -104.5, 29.0 to -103.0, 29.8 to -101.0, 27.5 to -99.5, 25.9 to -97.1,
        27.8 to -97.0, 29.3 to -94.8, 29.8 to -93.8, 29.1 to -90.5, 29.1 to -89.2,
        30.3 to -88.8, 30.2 to -86.5, 29.9 to -85.0, 29.7 to -83.6, 27.9 to -82.8,
        25.8 to -81.7, 25.1 to -80.4, 27.0 to -80.1, 29.5 to -81.1, 31.0 to -81.4,
        32.8 to -79.9, 33.9 to -78.0, 35.2 to -75.5, 36.9 to -76.0, 38.0 to -75.3,
        39.5 to -74.3, 40.5 to -74.0, 40.9 to -72.2, 41.5 to -71.2, 42.0 to -70.0,
        43.1 to -70.7, 44.5 to -68.2, 45.0 to -67.0, 47.4 to -68.3, 47.2 to -69.5,
        45.2 to -71.5, 45.0 to -74.8, 43.6 to -76.2, 43.3 to -79.1, 42.3 to -83.0,
        43.6 to -82.5, 45.7 to -84.7, 46.5 to -84.4, 46.9 to -88.0, 46.8 to -92.1,
        48.2 to -89.5, 49.0 to -95.2, 49.0 to -104.0, 49.0 to -116.0, 48.99 to -123.0
    )

    // Simplified Alaska polygon (normalized inside inset box)
    private val alaska = listOf(
        70.5 to -156.0, 69.5 to -141.0, 60.5 to -141.0, 56.0 to -131.0, 55.0 to -133.5,
        59.5 to -139.5, 60.0 to -149.0, 56.0 to -158.0, 54.5 to -165.0, 58.5 to -161.0,
        61.0 to -165.5, 65.5 to -167.5, 68.5 to -166.0, 70.5 to -156.0
    )

    // Simplified Hawaii islands (major dot clusters)
    private val hawaii = listOf(
        22.05 to -159.5, 21.45 to -158.0, 20.8 to -156.3, 19.6 to -155.5
    )

    private var alerts: List<EasAlert> = emptyList()
    private var showTests: Boolean = true
    private var selectedKey: String? = null
    private var projectedPins: List<ProjectedPin> = emptyList()
    var onPinSelected: ((EasAlert) -> Unit)? = null

    private var bgCol = Color.parseColor("#090C11")
    private var landCol = Color.parseColor("#17202C")
    private var borderCol = Color.parseColor("#334155")
    private var gridCol = Color.parseColor("#1D2633")
    private var realPinCol = Color.parseColor("#EF4444")
    private var testPinCol = Color.parseColor("#38BDF8")
    private var selectedRingCol = Color.parseColor("#F59E0B")
    private var labelCol = Color.parseColor("#F1F5F9")

    private val landPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.2f
        strokeJoin = Paint.Join.ROUND
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f
        pathEffect = DashPathEffect(floatArrayOf(6f, 6f), 0f)
    }
    private val pinPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 24f
        typeface = Typeface.DEFAULT_BOLD
    }
    private val insetLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 20f
        alpha = 170
    }

    fun setThemeColors(
        bg: String,
        land: String,
        border: String,
        grid: String,
        realPin: String,
        testPin: String,
        selectedRing: String,
        label: String
    ) {
        bgCol = Color.parseColor(bg)
        landCol = Color.parseColor(land)
        borderCol = Color.parseColor(border)
        gridCol = Color.parseColor(grid)
        realPinCol = Color.parseColor(realPin)
        testPinCol = Color.parseColor(testPin)
        selectedRingCol = Color.parseColor(selectedRing)
        labelCol = Color.parseColor(label)
        invalidate()
    }

    fun setAlerts(list: List<EasAlert>, showTestsOnMap: Boolean, selectedDedupeKey: String?) {
        alerts = list
        showTests = showTestsOnMap
        selectedKey = selectedDedupeKey
        invalidate()
    }

    private fun projectLower48(lat: Double, lon: Double, rect: RectF): Pair<Float, Float> {
        val minLon = -126.0
        val maxLon = -66.0
        val minLat = 24.0
        val maxLat = 50.0
        val nx = ((lon - minLon) / (maxLon - minLon)).toFloat()
        val ny = ((maxLat - lat) / (maxLat - minLat)).toFloat()
        return (rect.left + nx * rect.width()) to (rect.top + ny * rect.height())
    }

    private fun projectAlaska(lat: Double, lon: Double, rect: RectF): Pair<Float, Float> {
        val minLon = -170.0
        val maxLon = -129.0
        val minLat = 52.0
        val maxLat = 72.0
        val nx = ((lon - minLon) / (maxLon - minLon)).toFloat()
        val ny = ((maxLat - lat) / (maxLat - minLat)).toFloat()
        return (rect.left + nx * rect.width()) to (rect.top + ny * rect.height())
    }

    private fun projectHawaii(lat: Double, lon: Double, rect: RectF): Pair<Float, Float> {
        val minLon = -161.0
        val maxLon = -154.0
        val minLat = 18.5
        val maxLat = 22.8
        val nx = ((lon - minLon) / (maxLon - minLon)).toFloat()
        val ny = ((maxLat - lat) / (maxLat - minLat)).toFloat()
        return (rect.left + nx * rect.width()) to (rect.top + ny * rect.height())
    }

    private fun projectAlert(lat: Double, lon: Double, mainRect: RectF, akRect: RectF, hiRect: RectF): Pair<Float, Float>? {
        return when {
            lat >= 52.0 && lon <= -129.0 -> projectAlaska(lat, lon, akRect)
            lat in 18.0..23.5 && lon in -161.5..-153.5 -> projectHawaii(lat, lon, hiRect)
            lat in 23.0..51.0 && lon in -126.5..-65.5 -> projectLower48(lat, lon, mainRect)
            else -> null
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 10f || h <= 10f) return

        val density = resources.displayMetrics.density
        val pad = 10f * density
        canvas.drawColor(bgCol)

        val mainRect = RectF(pad, pad, w - pad, h - pad)
        val akRect = RectF(pad + 2f * density, h - pad - h * 0.28f, pad + w * 0.20f, h - pad - 2f * density)
        val hiRect = RectF(akRect.right + 6f * density, h - pad - h * 0.19f, akRect.right + w * 0.13f, h - pad - 2f * density)

        landPaint.color = landCol
        borderPaint.color = borderCol
        gridPaint.color = gridCol
        insetLabelPaint.color = labelCol
        labelPaint.color = labelCol
        labelPaint.textSize = 10.5f * density
        insetLabelPaint.textSize = 9f * density

        // Subtle meridian / parallel grid
        for (lon in listOf(-115.0, -104.0, -93.0, -82.0)) {
            val (gx, _) = projectLower48(37.0, lon, mainRect)
            canvas.drawLine(gx, mainRect.top, gx, mainRect.bottom, gridPaint)
        }
        for (lat in listOf(31.0, 38.0, 44.0)) {
            val (_, gy) = projectLower48(lat, -96.0, mainRect)
            canvas.drawLine(mainRect.left, gy, mainRect.right, gy, gridPaint)
        }

        // Contiguous US polygon
        val path = Path()
        lower48.forEachIndexed { idx, (lat, lon) ->
            val (px, py) = projectLower48(lat, lon, mainRect)
            if (idx == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        path.close()
        canvas.drawPath(path, landPaint)
        canvas.drawPath(path, borderPaint)

        // Alaska inset
        val akPath = Path()
        alaska.forEachIndexed { idx, (lat, lon) ->
            val (px, py) = projectAlaska(lat, lon, akRect)
            if (idx == 0) akPath.moveTo(px, py) else akPath.lineTo(px, py)
        }
        akPath.close()
        canvas.drawPath(akPath, landPaint)
        canvas.drawPath(akPath, borderPaint)
        canvas.drawText("AK", akRect.left + 4f * density, akRect.bottom - 3f * density, insetLabelPaint)

        // Hawaii inset
        hawaii.forEach { (lat, lon) ->
            val (px, py) = projectHawaii(lat, lon, hiRect)
            canvas.drawCircle(px, py, 3.2f * density, landPaint)
            canvas.drawCircle(px, py, 3.2f * density, borderPaint)
        }
        canvas.drawText("HI", hiRect.left + 2f * density, hiRect.bottom - 3f * density, insetLabelPaint)

        // Draw pins
        val nextPins = ArrayList<ProjectedPin>()
        var selectedPin: ProjectedPin? = null
        alerts.forEach { alert ->
            if (!alert.isRealAlert && !showTests) return@forEach
            val lat = alert.lat ?: return@forEach
            val lon = alert.lon ?: return@forEach
            val pt = projectAlert(lat, lon, mainRect, akRect, hiRect) ?: return@forEach
            val pin = ProjectedPin(alert, pt.first, pt.second)
            nextPins.add(pin)

            val isSelected = selectedKey != null && (alert.dedupeKey.ifEmpty { alert.eventId.toString() } == selectedKey)
            val baseCol = if (alert.isRealAlert) realPinCol else testPinCol
            val r = (if (alert.isRealAlert) 5.5f else 4f) * density
            haloPaint.color = Color.argb(if (isSelected) 120 else 65, Color.red(baseCol), Color.green(baseCol), Color.blue(baseCol))
            canvas.drawCircle(pin.x, pin.y, r * (if (isSelected) 2.5f else 1.9f), haloPaint)
            pinPaint.color = baseCol
            canvas.drawCircle(pin.x, pin.y, r, pinPaint)
            if (isSelected) {
                selectedPin = pin
                ringPaint.color = selectedRingCol
                canvas.drawCircle(pin.x, pin.y, r * 1.9f, ringPaint)
            }
        }
        projectedPins = nextPins

        // Callout tag on selected pin
        selectedPin?.let { p ->
            val txt = p.alert.eventCode.ifEmpty { "ALERT" }.take(12)
            val tw = labelPaint.measureText(txt)
            val tx = (p.x + 10f * density).coerceAtMost(w - tw - 12f * density).coerceAtLeast(8f * density)
            val ty = (p.y - 8f * density).coerceAtLeast(18f * density)
            val pill = RectF(tx - 4f * density, ty - 11f * density, tx + tw + 4f * density, ty + 4f * density)
            pinPaint.color = bgCol
            canvas.drawRoundRect(pill, 4f * density, 4f * density, pinPaint)
            ringPaint.color = selectedRingCol
            ringPaint.strokeWidth = 1.5f
            canvas.drawRoundRect(pill, 4f * density, 4f * density, ringPaint)
            canvas.drawText(txt, tx, ty, labelPaint)
            ringPaint.strokeWidth = 3f
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_UP) {
            val hitRadius = 28f * resources.displayMetrics.density
            val best = projectedPins
                .map { it to hypot((it.x - event.x).toDouble(), (it.y - event.y).toDouble()) }
                .filter { it.second <= hitRadius }
                .minByOrNull { it.second }
                ?.first
            if (best != null) {
                selectedKey = best.alert.dedupeKey.ifEmpty { best.alert.eventId.toString() }
                onPinSelected?.invoke(best.alert)
                invalidate()
                performClick()
                return true
            }
        }
        return event.action == MotionEvent.ACTION_DOWN || super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}

object WarnAlertStore {
    private const val FILE_NAME = "warn_alerts.json"
    private const val MAX_ALERTS = 150
    private val lock = Any()

    fun loadAll(ctx: Context): List<EasAlert> = synchronized(lock) {
        val f = File(ctx.filesDir, FILE_NAME)
        if (!f.exists()) return emptyList()
        return try {
            val arr = JSONArray(f.readText())
            val out = ArrayList<EasAlert>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val urlsArr = o.optJSONArray("urls") ?: JSONArray()
                val urls = ArrayList<String>()
                for (j in 0 until urlsArr.length()) urls.add(urlsArr.optString(j))
                val fieldsObj = o.optJSONObject("allFields") ?: JSONObject()
                val fields = LinkedHashMap<String, String>()
                val keys = fieldsObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    fields[k] = fieldsObj.optString(k)
                }
                val lat = if (o.has("lat") && !o.isNull("lat")) o.optDouble("lat") else null
                val lon = if (o.has("lon") && !o.isNull("lon")) o.optDouble("lon") else null
                out.add(
                    EasAlert(
                        eventId = o.optInt("eventId"),
                        originator = o.optString("originator"),
                        eventCode = o.optString("eventCode"),
                        text = o.optString("text"),
                        timestampMs = o.optLong("timestampMs"),
                        isRealAlert = o.optBoolean("isRealAlert", true),
                        dedupeKey = o.optString("dedupeKey"),
                        source = o.optString("source", "CMAC 2.0"),
                        status = o.optString("status"),
                        messageType = o.optString("messageType"),
                        category = o.optString("category"),
                        responseType = o.optString("responseType"),
                        severity = o.optString("severity"),
                        urgency = o.optString("urgency"),
                        certainty = o.optString("certainty"),
                        area = o.optString("area"),
                        polygon = o.optString("polygon"),
                        circle = o.optString("circle"),
                        geocode = o.optString("geocode"),
                        sentTime = o.optString("sentTime"),
                        effectiveTime = o.optString("effectiveTime"),
                        onsetTime = o.optString("onsetTime"),
                        expiresTime = o.optString("expiresTime"),
                        durationLabel = o.optString("durationLabel"),
                        instruction = o.optString("instruction"),
                        urls = urls,
                        allFields = fields,
                        rawXml = o.optString("rawXml"),
                        lat = lat,
                        lon = lon
                    )
                )
            }
            out
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun addOrUpdate(ctx: Context, alert: EasAlert): List<EasAlert> = synchronized(lock) {
        val current = loadAll(ctx).toMutableList()
        val key = alert.dedupeKey.ifEmpty { "${alert.source}|${alert.eventCode}|${alert.eventId}" }
        val existingIdx = current.indexOfFirst { it.dedupeKey.ifEmpty { "${it.source}|${it.eventCode}|${it.eventId}" } == key }
        if (existingIdx >= 0) {
            current.removeAt(existingIdx)
        }
        current.add(0, alert.copy(dedupeKey = key))
        val trimmed = current.take(MAX_ALERTS)
        saveAllLocked(ctx, trimmed)
        trimmed
    }

    fun clear(ctx: Context) = synchronized(lock) {
        try { File(ctx.filesDir, FILE_NAME).delete() } catch (_: Exception) {}
    }

    private fun saveAllLocked(ctx: Context, list: List<EasAlert>) {
        try {
            val arr = JSONArray()
            list.forEach { a ->
                val o = JSONObject()
                o.put("eventId", a.eventId)
                o.put("originator", a.originator)
                o.put("eventCode", a.eventCode)
                o.put("text", a.text)
                o.put("timestampMs", a.timestampMs)
                o.put("isRealAlert", a.isRealAlert)
                o.put("dedupeKey", a.dedupeKey)
                o.put("source", a.source)
                o.put("status", a.status)
                o.put("messageType", a.messageType)
                o.put("category", a.category)
                o.put("responseType", a.responseType)
                o.put("severity", a.severity)
                o.put("urgency", a.urgency)
                o.put("certainty", a.certainty)
                o.put("area", a.area)
                o.put("polygon", a.polygon)
                o.put("circle", a.circle)
                o.put("geocode", a.geocode)
                o.put("sentTime", a.sentTime)
                o.put("effectiveTime", a.effectiveTime)
                o.put("onsetTime", a.onsetTime)
                o.put("expiresTime", a.expiresTime)
                o.put("durationLabel", a.durationLabel)
                o.put("instruction", a.instruction)
                val urlsArr = JSONArray()
                a.urls.forEach { urlsArr.put(it) }
                o.put("urls", urlsArr)
                val fieldsObj = JSONObject()
                a.allFields.forEach { (k, v) -> fieldsObj.put(k, v) }
                o.put("allFields", fieldsObj)
                o.put("rawXml", a.rawXml)
                if (a.lat != null && a.lon != null) {
                    o.put("lat", a.lat)
                    o.put("lon", a.lon)
                }
                arr.put(o)
            }
            File(ctx.filesDir, FILE_NAME).writeText(arr.toString())
        } catch (_: Exception) {}
    }
}
