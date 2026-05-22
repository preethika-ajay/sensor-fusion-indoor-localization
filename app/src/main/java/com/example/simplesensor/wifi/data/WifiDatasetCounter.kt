package com.example.simplesensor.wifi.data

import java.io.File

data class WifiCellScanCount(
    val freshScans: Int,
    val cachedScans: Int,
    val freshRssSamples: Int,
    val cachedRssSamples: Int
) {
    val totalScans: Int
        get() = freshScans + cachedScans

    val totalRssSamples: Int
        get() = freshRssSamples + cachedRssSamples
}

object WifiDatasetCounter {

    fun countByCell(csvFile: File): Map<String, WifiCellScanCount> {
        if (!csvFile.exists()) {
            return emptyMap()
        }

        val rows = csvFile.readLines()
        if (rows.size <= 1) {
            return emptyMap()
        }

        val header = parseCsvLine(rows.first())
        val scanKeysByCell = mutableMapOf<String, MutableSet<ScanKey>>()
        val rssSamplesByCellAndType = mutableMapOf<Pair<String, String>, Int>()

        rows.drop(1).forEach { line ->
            if (line.isBlank()) {
                return@forEach
            }

            val values = parseCsvLine(line)
            if (values.size != header.size) {
                return@forEach
            }

            val row = header.zip(values).toMap()
            val cell = row["cell"].orEmpty()
            val resultType = row["result_type"].orEmpty()
            val timestampMs = row["timestamp_ms"]?.toLongOrNull() ?: return@forEach
            if (cell.isBlank()) {
                return@forEach
            }

            scanKeysByCell.getOrPut(cell) { mutableSetOf() }.add(
                ScanKey(timestampMs = timestampMs, resultType = resultType)
            )
            val sampleKey = cell to resultType
            rssSamplesByCellAndType[sampleKey] = (rssSamplesByCellAndType[sampleKey] ?: 0) + 1
        }

        return scanKeysByCell.mapValues { (cell, scanKeys) ->
            WifiCellScanCount(
                freshScans = scanKeys.count { key -> key.resultType == "fresh" },
                cachedScans = scanKeys.count { key -> key.resultType == "cached" },
                freshRssSamples = rssSamplesByCellAndType[cell to "fresh"] ?: 0,
                cachedRssSamples = rssSamplesByCellAndType[cell to "cached"] ?: 0
            )
        }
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
        val timestampMs: Long,
        val resultType: String
    )
}
