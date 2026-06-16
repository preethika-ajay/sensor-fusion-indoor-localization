package com.example.simplesensor.wifi.data

import android.content.Context
import com.example.simplesensor.wifi.model.RssReading
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class WifiSampleLogger(context: Context) {

    private val outputFile = File(context.filesDir, FILE_NAME)
    private val timestampFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.getDefault())

    val filePath: String
        get() = outputFile.absolutePath

    fun clear() {
        if (outputFile.exists()) {
            outputFile.delete()
        }
    }

    fun seedFromAssetIfMissing(context: Context, assetName: String = FILE_NAME) {
        if (outputFile.exists()) {
            return
        }
        context.assets.open(assetName).use { input ->
            outputFile.outputStream().use { output ->
                input.copyTo(output)
            }
        }
    }

    fun appendScan(cellLabel: String, readings: List<RssReading>, resultType: String) {
        if (!outputFile.exists()) {
            outputFile.writeText(CSV_HEADER)
        }

        val scanSize = readings.size
        val rows = readings.mapIndexed { index, reading ->
            listOf(
                reading.timestampMs.toString(),
                timestampFormat.format(Date(reading.timestampMs)),
                cellLabel,
                resultType,
                scanSize.toString(),
                (index + 1).toString(),
                csvEscape(reading.ssid),
                reading.bssid,
                reading.rssiDbm.toString(),
                reading.frequencyMHz.toString(),
                csvEscape(reading.capabilities),
                reading.channelWidth.toString(),
                reading.isPasspointNetwork.toString(),
                reading.is80211mcResponder.toString(),
                reading.isLocallyAdministeredBssid.toString()
            ).joinToString(separator = ",")
        }

        outputFile.appendText(rows.joinToString(separator = "\n", postfix = "\n"))
    }

    private fun csvEscape(value: String): String {
        val escaped = value.replace("\"", "\"\"")
        return "\"$escaped\""
    }

    private companion object {
        const val FILE_NAME = "wifi_rss_samples.csv"
        const val CSV_HEADER =
            "timestamp_ms," +
            "timestamp," +
            "cell,result_type," +
            "scan_size," +
            "rank," +
            "ssid," +
            "bssid," +
            "rssi_dbm," +
            "frequency_mhz," +
            "capabilities," +
            "channel_width," +
            "is_passpoint," +
            "is_80211mc_responder," +
            "is_locally_administered_bssid" +
            "\n"
    }
}
