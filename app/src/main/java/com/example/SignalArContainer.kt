package com.example

import android.content.Context
import com.example.data.local.PreferencesRepository
import com.example.data.local.SignalArDatabase
import com.example.data.repository.ScanRepository
import com.example.sensor.SpatialPoseTracker
import com.example.sensor.WifiTelemetryMonitor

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
}
