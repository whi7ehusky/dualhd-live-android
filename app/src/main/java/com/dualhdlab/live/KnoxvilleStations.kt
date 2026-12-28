package com.dualhdlab.live

data class KnoxvilleStation(
    val virtualMajor: Int,
    val callsign: String,
    val network: String,
    val rfChannel: Int,
    val centerMHz: Int
) {
    val centerHz: Long get() = centerMHz.toLong() * 1_000_000L
}

object KnoxvilleStations {
    val ALL = listOf(
        KnoxvilleStation(6, "WATE", "ABC", 26, 545),
        KnoxvilleStation(7, "WKNX", "Ind", 7, 177),
        KnoxvilleStation(8, "WVLT", "CBS", 34, 593),
        KnoxvilleStation(10, "WBIR", "NBC", 10, 195),
        KnoxvilleStation(15, "WKOP", "PBS", 29, 563),
        KnoxvilleStation(43, "WTNZ", "FOX", 15, 479),
        KnoxvilleStation(54, "WPXK", "ION", 18, 497)
    )

    fun lookup(input: String): KnoxvilleStation? {
        val cleaned = input.trim().uppercase()
        if (cleaned.isEmpty()) return null
        val match = Regex("^(\\d+)(?:\\.\\d+)?$").matchEntire(cleaned)
        if (match != null) {
            val major = match.groupValues[1].toIntOrNull() ?: return null
            return ALL.firstOrNull { it.virtualMajor == major }
        }
        return ALL.firstOrNull { it.callsign == cleaned || it.network.uppercase() == cleaned }
    }
}
