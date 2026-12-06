package com.kodersoft.data.repository

import com.kodersoft.data.local.ScanDao
import com.kodersoft.data.local.ScanSessionEntity
import com.kodersoft.data.local.ScanSessionWithPoints
import com.kodersoft.data.local.SignalPointEntity
import com.kodersoft.domain.model.ArSignalPoint
import com.kodersoft.domain.model.DevicePose
import com.kodersoft.domain.model.PlacementMode
import com.kodersoft.domain.model.SignalQuality
import com.kodersoft.domain.model.frequencyToBandLabel
import kotlinx.coroutines.flow.Flow
import kotlin.math.roundToInt

class ScanRepository(private val scanDao: ScanDao) {

    val allSessions: Flow<List<ScanSessionEntity>> = scanDao.observeAllSessions()

    fun observeSessionDetail(sessionId: Long): Flow<ScanSessionWithPoints?> =
        scanDao.observeSessionWithPoints(sessionId)

    suspend fun getSessionDetailOnce(sessionId: Long): ScanSessionWithPoints? =
        scanDao.getSessionWithPointsOnce(sessionId)

    /**
     * Persists a room scan locally, normalizing every 3D point relative to the user's
     * current Origin Anchor pose so the session can be accurately relocalized later.
     */
    suspend fun saveScanSession(
        name: String,
        landmarkNote: String,
        originPose: DevicePose,
        points: List<ArSignalPoint>
    ): Long {
        require(points.isNotEmpty()) { "Cannot save an empty scan session." }

        val rssiValues = points.map { it.rssiDbm }
        val avgRssi = rssiValues.average().roundToInt()
        val minRssi = rssiValues.min()
        val maxRssi = rssiValues.max()

        val strongCount = points.count { it.quality == SignalQuality.STRONG }
        val moderateCount = points.count { it.quality == SignalQuality.MODERATE }
        val weakCount = points.count { it.quality == SignalQuality.WEAK }

        val primarySsid = points
            .map { it.ssid }
            .filter { it.isNotBlank() && it != "SSID Hidden" }
            .groupingBy { it }
            .eachCount()
            .maxByOrNull { it.value }
            ?.key ?: "Wi-Fi Network"

        val primaryBand = points
            .map { frequencyToBandLabel(it.frequencyMhz) }
            .filter { it != "--" }
            .groupingBy { it }
            .eachCount()
            .maxByOrNull { it.value }
            ?.key ?: "--"

        val sessionEntity = ScanSessionEntity(
            name = name.trim(),
            ssid = primarySsid,
            primaryBand = primaryBand,
            createdAtEpochMs = System.currentTimeMillis(),
            pointCount = points.size,
            avgRssiDbm = avgRssi,
            minRssiDbm = minRssi,
            maxRssiDbm = maxRssi,
            strongCount = strongCount,
            moderateCount = moderateCount,
            weakCount = weakCount,
            originLandmarkNote = landmarkNote.trim(),
            originAzimuthDeg = originPose.azimuthDeg,
            externalAnchorId = null
        )

        // Store points relative to current Origin Anchor position (Single Origin Anchor pattern)
        val pointEntities = points.map { pt ->
            SignalPointEntity(
                sessionId = 0L,
                worldX = pt.worldX - originPose.posX,
                worldY = pt.worldY - originPose.posY,
                worldZ = pt.worldZ - originPose.posZ,
                rssiDbm = pt.rssiDbm,
                quality = pt.quality.name,
                ssid = pt.ssid,
                frequencyMhz = pt.frequencyMhz,
                linkSpeedMbps = pt.linkSpeedMbps,
                placementMode = pt.placementMode.name,
                timestampEpochMs = pt.timestampEpochMs
            )
        }

        return scanDao.saveSessionWithPoints(sessionEntity, pointEntities)
    }

    suspend fun deleteSession(sessionId: Long) {
        scanDao.deleteSessionById(sessionId)
    }
}

fun SignalPointEntity.toDomainModel(): ArSignalPoint = ArSignalPoint(
    id = id,
    worldX = worldX,
    worldY = worldY,
    worldZ = worldZ,
    rssiDbm = rssiDbm,
    quality = runCatching { SignalQuality.valueOf(quality) }.getOrDefault(SignalQuality.MODERATE),
    ssid = ssid,
    frequencyMhz = frequencyMhz,
    linkSpeedMbps = linkSpeedMbps,
    placementMode = runCatching { PlacementMode.valueOf(placementMode) }.getOrDefault(PlacementMode.MANUAL),
    timestampEpochMs = timestampEpochMs
)
