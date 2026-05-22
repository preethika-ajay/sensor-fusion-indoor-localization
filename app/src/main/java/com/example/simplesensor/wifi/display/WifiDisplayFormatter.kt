package com.example.simplesensor.wifi.display

import com.example.simplesensor.wifi.model.RssReading
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class WifiDisplayFormatter {

    private val logTimeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    fun resultType(resultsUpdated: Boolean): String {
        return if (resultsUpdated) "fresh" else "cached"
    }

    fun scanTime(timestampMs: Long): String {
        return logTimeFormat.format(Date(timestampMs))
    }

    fun formatWifiTable(readings: List<RssReading>): String {
        val header = "%-4s %-6s %-18s %s".format("Rank", "RSSI", "BSSID", "SSID")
        val rows = readings.take(MAX_WIFI_TABLE_ROWS).mapIndexed { index, reading ->
            "%-4d %-6s %-18s %s".format(
                index + 1,
                "${reading.rssiDbm}",
                reading.bssid,
                reading.ssid
            )
        }
        return (listOf(header) + rows).joinToString(separator = "\n")
    }

    fun formatLogLine(readings: List<RssReading>, resultType: String, rawScanSize: Int): String {
        val timestamp = readings.firstOrNull()?.timestampMs?.let(::scanTime) ?: scanTime(System.currentTimeMillis())
        if (readings.isEmpty()) {
            return "$timestamp  $resultType  kept 0/$rawScanSize APs"
        }

        val scanSummary = readings.joinToString(separator = "\n") { reading ->
            "  ${reading.ssid}  ${reading.bssid}  ${reading.rssiDbm} dBm  ${reading.frequencyMHz} MHz"
        }
        return "$timestamp  $resultType  kept ${readings.size}/$rawScanSize APs\n$scanSummary"
    }

    private companion object {
        const val MAX_WIFI_TABLE_ROWS = 12
    }
}
