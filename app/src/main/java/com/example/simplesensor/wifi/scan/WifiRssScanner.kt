package com.example.simplesensor.wifi.scan

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.location.LocationManager
import android.net.wifi.ScanResult
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.example.simplesensor.wifi.model.RssReading

class WifiRssScanner(
    private val context: Context,
    private val onResults: (List<RssReading>, Boolean) -> Unit,
    private val onStatus: (String) -> Unit
) {

    private val appContext = context.applicationContext
    private val wifiManager = appContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
    private val locationManager = appContext.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private val handler = Handler(Looper.getMainLooper())
    private var isReceiverRegistered = false
    private val fallbackReadRunnable = Runnable {
        readLatestResults(resultsUpdated = false, source = "fallback")
    }

    private val scanReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val resultsUpdated = intent?.getBooleanExtra(WifiManager.EXTRA_RESULTS_UPDATED, false) ?: false
            handler.removeCallbacks(fallbackReadRunnable)
            readLatestResults(resultsUpdated, source = "broadcast")
        }
    }

    fun start() {
        if (!isReceiverRegistered) {
            val filter = IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                appContext.registerReceiver(scanReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("DEPRECATION")
                appContext.registerReceiver(scanReceiver, filter)
            }
            isReceiverRegistered = true
        }
        readLatestResults(resultsUpdated = false, source = "cached")
    }

    fun stop() {
        handler.removeCallbacks(fallbackReadRunnable)

        if (!isReceiverRegistered) {
            return
        }

        appContext.unregisterReceiver(scanReceiver)
        isReceiverRegistered = false
    }

    fun requestScan() {
        if (!wifiManager.isWifiEnabled) {
            onStatus("Wi-Fi is disabled. Enable Wi-Fi on the phone.")
            readLatestResults(resultsUpdated = false, source = "cached")
            return
        }

        if (!isLocationEnabled()) {
            onStatus("Location services are disabled. Enable Settings > Location.")
            readLatestResults(resultsUpdated = false, source = "cached")
            return
        }

        try {
            @Suppress("DEPRECATION")
            val scanStarted = wifiManager.startScan()
            if (scanStarted) {
                onStatus("Wi-Fi scan requested; waiting for results")
                handler.removeCallbacks(fallbackReadRunnable)
                handler.postDelayed(fallbackReadRunnable, FALLBACK_READ_DELAY_MS)
            } else {
                onStatus("Scan request throttled or failed; showing latest cached results")
                readLatestResults(resultsUpdated = false, source = "cached")
            }
        } catch (securityException: SecurityException) {
            onStatus("Missing Wi-Fi/location permission for scan")
        }
    }

    private fun readLatestResults(resultsUpdated: Boolean, source: String) {
        try {
            val timestampMs = System.currentTimeMillis()
            val readings = wifiManager.scanResults
                .filter { result -> result.BSSID != null }
                .sortedByDescending { result -> result.level }
                .map { result -> result.toRssReading(timestampMs) }

            if (readings.isEmpty()) {
                onStatus("No Wi-Fi scan results from $source. Check Wi-Fi, Location, and permission.")
            }
            onResults(readings, resultsUpdated)
        } catch (securityException: SecurityException) {
            onStatus("Cannot read scan results: enable location permission and Location services")
        }
    }

    private fun isLocationEnabled(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            locationManager.isLocationEnabled
        } else {
            @Suppress("DEPRECATION")
            locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        }
    }

    private fun ScanResult.toRssReading(timestampMs: Long): RssReading {
        @Suppress("DEPRECATION")
        val networkName = SSID.takeIf { it.isNotBlank() } ?: "<hidden>"
        return RssReading(
            ssid = networkName,
            bssid = BSSID,
            rssiDbm = level,
            frequencyMHz = frequency,
            timestampMs = timestampMs,
            scanTimestampUs = timestamp,
            capabilities = capabilities,
            channelWidth = channelWidth,
            isPasspointNetwork = isPasspointNetwork,
            is80211mcResponder = is80211mcResponder,
            isLocallyAdministeredBssid = BSSID.isLocallyAdministeredMacAddress()
        )
    }

    private fun String.isLocallyAdministeredMacAddress(): Boolean {
        val firstOctet = split(":").firstOrNull()?.toIntOrNull(radix = 16) ?: return false
        return firstOctet and LOCALLY_ADMINISTERED_MAC_MASK != 0
    }

    private companion object {
        const val FALLBACK_READ_DELAY_MS = 2_000L
        const val LOCALLY_ADMINISTERED_MAC_MASK = 0x02
    }
}
