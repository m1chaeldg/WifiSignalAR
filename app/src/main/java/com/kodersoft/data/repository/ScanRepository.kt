package com.kodersoft.data.repository

import com.kodersoft.data.local.ScanDao
import com.kodersoft.data.local.ScanSessionEntity
import com.kodersoft.data.local.ScanSessionWithPoints
import com.kodersoft.data.local.SignalPointEntity
import com.kodersoft.domain.model.ArSignalPoint
import com.kodersoft.domain.model.DevicePose
import com.kodersoft.domain.model.MAX_LANDMARK_NOTE_LENGTH
import com.kodersoft.domain.model.MAX_SCAN_NAME_LENGTH
import com.kodersoft.domain.model.MAX_SSID_LENGTH
import com.kodersoft.domain.model.PlacementMode
import com.kodersoft.domain.model.SignalQuality
import com.kodersoft.domain.model.frequencyToBandLabel
import com.kodersoft.domain.model.sanitizeFiniteCoordinate
import com.kodersoft.domain.model.sanitizeUntrustedLabel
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

        val cleanName = sanitizeUntrustedLabel(name, MAX_SCAN_NAME_LENGTH)
        require(cleanName.isNotEmpty()) { "Room or zone name cannot be blank." }
        val cleanLandmark = sanitizeUntrustedLabel(landmarkNote, MAX_LANDMARK_NOTE_LENGTH)

        val rssiValues = points.map { it.rssiDbm }
        val avgRssi = rssiValues.average().roundToInt()
        val minRssi = rssiValues.min()
        val maxRssi = rssiValues.max()

        val strongCount = points.count { it.quality == SignalQuality.STRONG }
        val moderateCount = points.count { it.quality == SignalQuality.MODERATE }
        val weakCount = points.count { it.quality == SignalQuality.WEAK }

        val primarySsid = points
            .map { sanitizeUntrustedLabel(it.ssid, MAX_SSID_LENGTH) }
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

        val safeAzimuth = if (originPose.azimuthDeg.isFinite()) {
            ((originPose.azimuthDeg % 360f) + 360f) % 360f
        } else {
            0f
        }
        val originX = sanitizeFiniteCoordinate(originPose.posX)
        val originY = sanitizeFiniteCoordinate(originPose.posY)
        val originZ = sanitizeFiniteCoordinate(originPose.posZ)

        val sessionEntity = ScanSessionEntity(
            name = cleanName,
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
            originLandmarkNote = cleanLandmark,
            originAzimuthDeg = safeAzimuth,
            externalAnchorId = null
        )

        // Store points relative to current Origin Anchor position (Single Origin Anchor pattern)
        val pointEntities = points.map { pt ->
            val cleanPointSsid = sanitizeUntrustedLabel(pt.ssid, MAX_SSID_LENGTH)
                .ifBlank { "SSID Hidden" }
            SignalPointEntity(
                sessionId = 0L,
                worldX = sanitizeFiniteCoordinate(pt.worldX - originX),
                worldY = sanitizeFiniteCoordinate(pt.worldY - originY),
                worldZ = sanitizeFiniteCoordinate(pt.worldZ - originZ),
                rssiDbm = pt.rssiDbm,
                quality = pt.quality.name,
                ssid = cleanPointSsid,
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
