package com.example.simplesensor.wifi.display

import com.example.simplesensor.wifi.model.RssReading

class WifiSessionSummary {

    private val samplesByBssid = mutableMapOf<String, MutableList<RssReading>>()

    fun clear() {
        samplesByBssid.clear()
    }

    fun addSamples(readings: List<RssReading>) {
        readings.forEach { reading ->
            samplesByBssid.getOrPut(reading.bssid) { mutableListOf() }.add(reading)
        }
    }

    fun format(): String {
        if (samplesByBssid.isEmpty()) {
            return "No samples collected in this app session yet"
        }

        val header = "%-18s %-5s %-5s %-5s %-5s %s".format("BSSID", "N", "Avg", "Min", "Max", "SSID")
        val rows = samplesByBssid.entries
            .map { (_, samples) ->
                val latest = samples.last()
                val averageRssi = samples.map { it.rssiDbm }.average().toInt()
                val minRssi = samples.minOf { it.rssiDbm }
                val maxRssi = samples.maxOf { it.rssiDbm }
                SummaryRow(
                    bssid = latest.bssid,
                    ssid = latest.ssid,
                    sampleCount = samples.size,
                    averageRssi = averageRssi,
                    minRssi = minRssi,
                    maxRssi = maxRssi
                )
            }
            .sortedByDescending { it.averageRssi }
            .take(MAX_WIFI_SUMMARY_ROWS)
            .map { row ->
                "%-18s %-5d %-5d %-5d %-5d %s".format(
                    row.bssid,
                    row.sampleCount,
                    row.averageRssi,
                    row.minRssi,
                    row.maxRssi,
                    row.ssid
                )
            }

        return (listOf(header) + rows).joinToString(separator = "\n")
    }

    private data class SummaryRow(
        val bssid: String,
        val ssid: String,
        val sampleCount: Int,
        val averageRssi: Int,
        val minRssi: Int,
        val maxRssi: Int
    )

    private companion object {
        const val MAX_WIFI_SUMMARY_ROWS = 12
    }
}
