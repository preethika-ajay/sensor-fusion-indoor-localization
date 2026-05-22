package com.example.simplesensor.wifi.model

data class RssReading(
    val ssid: String,
    val bssid: String,
    val rssiDbm: Int,
    val frequencyMHz: Int,
    val timestampMs: Long,
    val scanTimestampUs: Long,
    val capabilities: String,
    val channelWidth: Int,
    val isPasspointNetwork: Boolean,
    val is80211mcResponder: Boolean,
    val isLocallyAdministeredBssid: Boolean
)
