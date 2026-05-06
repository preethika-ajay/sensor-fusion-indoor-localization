package com.example.simplesensor.wifi.filter

import com.example.simplesensor.wifi.model.RssReading
import java.util.Locale

class WifiAccessPointFilter {

    val minimumRssiDbm: Int = MIN_COLLECTABLE_RSSI_DBM

    fun filter(readings: List<RssReading>): List<RssReading> {
        return readings.filter(::isCollectable)
    }

    fun noResultsMessage(): String {
        return "No APs passed filters: RSSI >= $minimumRssiDbm dBm and non-temporary SSID"
    }

    private fun isCollectable(reading: RssReading): Boolean {
        return reading.rssiDbm >= minimumRssiDbm &&
            !isLikelyTemporaryAccessPoint(reading) &&
            !reading.isLocallyAdministeredBssid
    }

    private fun isLikelyTemporaryAccessPoint(reading: RssReading): Boolean {
        val ssid = reading.ssid.lowercase(Locale.getDefault())
        if (TEMPORARY_SSID_KEYWORDS.any { keyword -> ssid.contains(keyword) }) {
            return true
        }

        return false
    }

    private companion object {
        const val MIN_COLLECTABLE_RSSI_DBM = -85
        val TEMPORARY_SSID_KEYWORDS = listOf(
            "hotspot",
            "iphone",
            "androidap",
            "galaxy",
            "pixel",
            "oneplus",
            "huawei",
            "xiaomi",
            "redmi",
            "oppo",
            "vivo",
            "honor"
        )
    }
}
