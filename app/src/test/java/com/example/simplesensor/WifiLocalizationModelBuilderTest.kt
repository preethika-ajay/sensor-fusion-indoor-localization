package com.example.simplesensor

import com.example.simplesensor.wifi.localization.KnnWifiModel
import com.example.simplesensor.wifi.localization.WifiLocalizationModelBuilder
import com.example.simplesensor.wifi.localization.WifiScanSample
import com.example.simplesensor.wifi.localization.stableRssi
import com.example.simplesensor.wifi.model.RssReading
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WifiLocalizationModelBuilderTest {

    @Test
    fun buildsModelFromFreshCollectedCellsAndPredictsExpectedCell() {
        val csvFile = File.createTempFile("wifi_rss_samples", ".csv")
        csvFile.writeText(syntheticCsv())

        val buildResult = WifiLocalizationModelBuilder().build(csvFile)
        val prediction = buildResult.model.predict(
            listOf(
                WifiScanSample(
                    cell = "PRED",
                    timestampMs = 10_000L,
                    readings = listOf(
                        reading("tu-ap-1", "00:11:22:33:44:55", -51, 10_000L),
                        reading("tu-ap-2", "00:11:22:33:44:66", -82, 10_000L)
                    )
                )
            )
        )

        assertTrue(buildResult.summary.contains("Cells: C1, C2, C3"))
        assertTrue(buildResult.summary.contains("  C1=4"))
        assertTrue(buildResult.summary.contains("  C2=4"))
        assertTrue(buildResult.summary.contains("  C3=4"))
        assertEquals("C1", prediction.bayesCell)
        assertEquals("C1", prediction.knnCell)
        assertTrue(prediction.bssidSignature.contains("00:11:22:33:44:55"))
    }

    @Test
    fun alphaTrimmedRssiReducesOneExtremeOutlier() {
        val cleanedRssi = listOf(-50, -51, -52, -53, -90).stableRssi()

        assertEquals(-52, cleanedRssi)
    }

    @Test
    fun knnRanksDiscriminativeBssidAboveFrequentOverlappingBssid() {
        val commonBssid = "00:11:22:33:44:10"
        val separatorBssid = "00:11:22:33:44:20"
        val scans = buildList {
            repeat(5) { index ->
                add(
                    scan(
                        cell = "C1",
                        timestampMs = 1_000L + index,
                        readings = listOf(
                            reading("common", commonBssid, -60, 1_000L + index),
                            reading("separator", separatorBssid, -45, 1_000L + index)
                        )
                    )
                )
                add(
                    scan(
                        cell = "C2",
                        timestampMs = 2_000L + index,
                        readings = listOf(
                            reading("common", commonBssid, -61, 2_000L + index),
                            reading("separator", separatorBssid, -84, 2_000L + index)
                        )
                    )
                )
                add(
                    scan(
                        cell = "C3",
                        timestampMs = 3_000L + index,
                        readings = listOf(
                            reading("common", commonBssid, -60, 3_000L + index)
                        )
                    )
                )
            }
        }

        val model = KnnWifiModel.train(scans)

        assertEquals(separatorBssid, model.signatureBssids.first())
        assertTrue(model.signatureDetails.first().contains("sep=39dB"))
    }

    private fun syntheticCsv(): String {
        val header = "timestamp_ms,timestamp,cell,result_type,scan_size,rank,ssid,bssid,rssi_dbm," +
            "frequency_mhz,capabilities,channel_width,is_passpoint,is_80211mc_responder," +
            "is_locally_administered_bssid"
        val rows = buildList {
            repeat(5) { index ->
                val timestamp = 1_000L + index
                add(row(timestamp, "C1", "fresh", "tu-ap-1", "00:11:22:33:44:55", -50 - index))
                add(row(timestamp, "C1", "fresh", "tu-ap-2", "00:11:22:33:44:66", -82))
                add(row(timestamp, "C1", "cached", "ignored", "00:11:22:33:44:77", -20))
            }
            repeat(5) { index ->
                val timestamp = 2_000L + index
                add(row(timestamp, "C2", "fresh", "tu-ap-1", "00:11:22:33:44:55", -84))
                add(row(timestamp, "C2", "fresh", "tu-ap-2", "00:11:22:33:44:66", -49 - index))
            }
            repeat(5) { index ->
                val timestamp = 3_000L + index
                add(row(timestamp, "C3", "fresh", "tu-ap-1", "00:11:22:33:44:55", -76))
                add(row(timestamp, "C3", "fresh", "tu-ap-3", "00:11:22:33:44:88", -47 - index))
            }
        }
        return (listOf(header) + rows).joinToString(separator = "\n")
    }

    private fun row(
        timestampMs: Long,
        cell: String,
        resultType: String,
        ssid: String,
        bssid: String,
        rssiDbm: Int
    ): String {
        return "$timestampMs,2026-05-05T12:00:00,$cell,$resultType,2,1,$ssid,$bssid,$rssiDbm," +
            "2412,[WPA2],0,false,false,false"
    }

    private fun reading(ssid: String, bssid: String, rssiDbm: Int, timestampMs: Long): RssReading {
        return RssReading(
            ssid = ssid,
            bssid = bssid,
            rssiDbm = rssiDbm,
            frequencyMHz = 2412,
            timestampMs = timestampMs,
            scanTimestampUs = 0L,
            capabilities = "[WPA2]",
            channelWidth = 0,
            isPasspointNetwork = false,
            is80211mcResponder = false,
            isLocallyAdministeredBssid = false
        )
    }

    private fun scan(cell: String, timestampMs: Long, readings: List<RssReading>): WifiScanSample {
        return WifiScanSample(
            cell = cell,
            timestampMs = timestampMs,
            readings = readings
        )
    }
}
