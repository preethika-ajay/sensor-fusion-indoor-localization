package com.example.simplesensor.wifi.data

import com.example.simplesensor.wifi.localization.WifiScanSample
import com.example.simplesensor.wifi.model.RssReading
import java.io.File

object WifiTrainingCsvReader {

    fun readFreshCellScans(csvFile: File): Map<String, List<WifiScanSample>> {
        if (!csvFile.exists()) {
            throw IllegalStateException("CSV file not found: ${csvFile.absolutePath}")
        }

        val rows = csvFile.readLines()
        if (rows.size <= 1) {
            throw IllegalStateException("CSV file has no samples yet")
        }

        val header = parseCsvLine(rows.first())
        val scansByKey = linkedMapOf<ScanKey, MutableList<RssReading>>()
        rows.drop(1).forEach { line ->
            if (line.isBlank()) {
                return@forEach
            }
            val values = parseCsvLine(line)
            val row = header.zip(values).toMap()
            val cell = row.getValue("cell")
            val resultType = row.getValue("result_type")
            if (!isSupportedCell(cell) || resultType != "fresh") {
                return@forEach
            }

            val timestampMs = row.getValue("timestamp_ms").toLong()
            val key = ScanKey(cell = cell, timestampMs = timestampMs)
            scansByKey.getOrPut(key) { mutableListOf() }.add(row.toRssReading())
        }

        return scansByKey
            .map { (key, readings) -> WifiScanSample(cell = key.cell, timestampMs = key.timestampMs, readings = readings) }
            .groupBy { scan -> scan.cell }
    }

    fun readFreshC1C2Scans(csvFile: File): Map<String, List<WifiScanSample>> {
        return readFreshCellScans(csvFile).filterKeys { cell -> cell == "C1" || cell == "C2" }
    }

    private fun Map<String, String>.toRssReading(): RssReading {
        return RssReading(
            ssid = getValue("ssid"),
            bssid = getValue("bssid"),
            rssiDbm = getValue("rssi_dbm").toInt(),
            frequencyMHz = getValue("frequency_mhz").toInt(),
            timestampMs = getValue("timestamp_ms").toLong(),
            scanTimestampUs = 0L,
            capabilities = getOrDefault("capabilities", ""),
            channelWidth = getOrDefault("channel_width", "0").toInt(),
            isPasspointNetwork = getOrDefault("is_passpoint", "false").toBoolean(),
            is80211mcResponder = getOrDefault("is_80211mc_responder", "false").toBoolean(),
            isLocallyAdministeredBssid = getOrDefault("is_locally_administered_bssid", "false").toBoolean()
        )
    }

    private fun parseCsvLine(line: String): List<String> {
        val values = mutableListOf<String>()
        val current = StringBuilder()
        var inQuotes = false
        var index = 0
        while (index < line.length) {
            val char = line[index]
            when {
                char == '"' && inQuotes && index + 1 < line.length && line[index + 1] == '"' -> {
                    current.append('"')
                    index += 1
                }
                char == '"' -> inQuotes = !inQuotes
                char == ',' && !inQuotes -> {
                    values.add(current.toString())
                    current.clear()
                }
                else -> current.append(char)
            }
            index += 1
        }
        values.add(current.toString())
        return values
    }

    private data class ScanKey(
        val cell: String,
        val timestampMs: Long
    )

    private fun isSupportedCell(cell: String): Boolean {
        val cellNumber = cell.removePrefix("C").toIntOrNull() ?: return false
        return cell.startsWith("C") && cellNumber in 1..10
    }
}
