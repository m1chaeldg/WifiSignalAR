package com.kodersoft.sensor

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.kodersoft.domain.model.HudPreferences
import com.kodersoft.domain.model.MAX_SSID_LENGTH
import com.kodersoft.domain.model.WifiTelemetry
import com.kodersoft.domain.model.classifySignalQuality
import com.kodersoft.domain.model.frequencyToBandLabel
import com.kodersoft.domain.model.frequencyToChannel
import com.kodersoft.domain.model.sanitizeUntrustedLabel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicReference

/**
 * Streams real Android hardware Wi-Fi telemetry (RSSI dBm, SSID, frequency band, channel,
 * and link speed Mbps) using ConnectivityManager.NetworkCallback + 1Hz WifiManager sampling.
 */
class WifiTelemetryMonitor(private val context: Context) {

    private val connectivityManager =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    private val wifiManager =
        context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager

    fun observeTelemetry(preferencesProvider: () -> HudPreferences): Flow<WifiTelemetry> = callbackFlow {
        val latestCallbackWifiInfo = AtomicReference<WifiInfo?>(null)

        val emitCurrentSnapshot: () -> Unit = {
            val prefs = preferencesProvider()
            trySend(readCurrentTelemetry(latestCallbackWifiInfo.get(), prefs))
        }

        val networkCallback = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            object : ConnectivityManager.NetworkCallback(FLAG_INCLUDE_LOCATION_INFO) {
                override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                    latestCallbackWifiInfo.set(capabilities.transportInfo as? WifiInfo)
                    emitCurrentSnapshot()
                }

                override fun onLost(network: Network) {
                    latestCallbackWifiInfo.set(null)
                    emitCurrentSnapshot()
                }
            }
        } else {
            object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        latestCallbackWifiInfo.set(capabilities.transportInfo as? WifiInfo)
                    }
                    emitCurrentSnapshot()
                }

                override fun onLost(network: Network) {
                    latestCallbackWifiInfo.set(null)
                    emitCurrentSnapshot()
                }
            }
        }

        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .build()

        runCatching {
            connectivityManager?.registerNetworkCallback(request, networkCallback)
        }

        val pollingJob = launch {
            while (isActive) {
                emitCurrentSnapshot()
                delay(1000L)
            }
        }

        awaitClose {
            pollingJob.cancel()
            runCatching {
                connectivityManager?.unregisterNetworkCallback(networkCallback)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun readCurrentTelemetry(
        callbackWifiInfo: WifiInfo?,
        prefs: HudPreferences
    ): WifiTelemetry {
        val hasFineLocation = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        val activeNetwork = connectivityManager?.activeNetwork
        val capabilities = activeNetwork?.let { connectivityManager.getNetworkCapabilities(it) }
        val isWifiTransport = capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true

        val wifiInfo: WifiInfo? = callbackWifiInfo
            ?: (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                capabilities?.transportInfo as? WifiInfo
            } else null)
            ?: runCatching { wifiManager?.connectionInfo }.getOrNull()

        val rssi = wifiInfo?.rssi ?: -127
        val validRssi = rssi in -119..-1
        val isConnected = isWifiTransport && validRssi

        if (!isConnected || wifiInfo == null) {
            return WifiTelemetry(
                isConnected = false,
                rssiDbm = -127,
                ssid = null,
                requiresLocationForSsid = !hasFineLocation,
                frequencyMhz = 0,
                channel = 0,
                bandLabel = "--",
                linkSpeedMbps = 0,
                quality = classifySignalQuality(
                    isConnected = false,
                    rssiDbm = -127,
                    strongThresholdDbm = prefs.strongThresholdDbm,
                    moderateThresholdDbm = prefs.moderateThresholdDbm
                ),
                timestampEpochMs = System.currentTimeMillis()
            )
        }

        val rawSsid = wifiInfo.ssid?.removeSurrounding("\"")
        val sanitizedSsid = sanitizeUntrustedLabel(rawSsid, MAX_SSID_LENGTH)
        val cleanedSsid = when {
            sanitizedSsid.isBlank() -> null
            sanitizedSsid.equals("<unknown ssid>", ignoreCase = true) -> null
            sanitizedSsid == "0x" -> null
            else -> sanitizedSsid
        }

        val freqMhz = wifiInfo.frequency.coerceAtLeast(0)
        val linkSpeed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && wifiInfo.rxLinkSpeedMbps > 0) {
            wifiInfo.rxLinkSpeedMbps
        } else {
            wifiInfo.linkSpeed.coerceAtLeast(0)
        }

        val quality = classifySignalQuality(
            isConnected = true,
            rssiDbm = rssi,
            strongThresholdDbm = prefs.strongThresholdDbm,
            moderateThresholdDbm = prefs.moderateThresholdDbm
        )

        return WifiTelemetry(
            isConnected = true,
            rssiDbm = rssi,
            ssid = cleanedSsid,
            requiresLocationForSsid = cleanedSsid == null && !hasFineLocation,
            frequencyMhz = freqMhz,
            channel = frequencyToChannel(freqMhz),
            bandLabel = frequencyToBandLabel(freqMhz),
            linkSpeedMbps = linkSpeed,
            quality = quality,
            timestampEpochMs = System.currentTimeMillis()
        )
    }
}
