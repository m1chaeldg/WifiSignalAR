package com.kodersoft

import android.content.Context
import com.kodersoft.ar.ArCoreSessionBridge
import com.kodersoft.data.local.PreferencesRepository
import com.kodersoft.data.local.SignalArDatabase
import com.kodersoft.data.repository.ScanRepository
import com.kodersoft.sensor.SpatialPoseTracker
import com.kodersoft.sensor.WifiTelemetryMonitor

class SignalArContainer(context: Context) {
    private val appContext = context.applicationContext

    val database: SignalArDatabase by lazy {
        SignalArDatabase.getInstance(appContext)
    }

    val scanRepository: ScanRepository by lazy {
        ScanRepository(database.scanDao())
    }

    val preferencesRepository: PreferencesRepository by lazy {
        PreferencesRepository(appContext)
    }

    val wifiTelemetryMonitor: WifiTelemetryMonitor by lazy {
        WifiTelemetryMonitor(appContext)
    }

    val spatialPoseTracker: SpatialPoseTracker by lazy {
        SpatialPoseTracker(appContext)
    }

    val arCoreSessionBridge: ArCoreSessionBridge by lazy {
        ArCoreSessionBridge()
    }
}
