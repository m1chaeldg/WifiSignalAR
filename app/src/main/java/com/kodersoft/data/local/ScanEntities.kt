package com.kodersoft.data.local

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

@Entity(tableName = "scan_sessions")
data class ScanSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val ssid: String,
    val primaryBand: String,
    val createdAtEpochMs: Long,
    val pointCount: Int,
    val avgRssiDbm: Int,
    val minRssiDbm: Int,
    val maxRssiDbm: Int,
    val strongCount: Int,
    val moderateCount: Int,
    val weakCount: Int,
    val originLandmarkNote: String,
    val originAzimuthDeg: Float,
    val externalAnchorId: String? = null
)

@Entity(
    tableName = "signal_points",
    foreignKeys = [
        ForeignKey(
            entity = ScanSessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["sessionId"])]
)
data class SignalPointEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val sessionId: Long,
    val worldX: Float,
    val worldY: Float,
    val worldZ: Float,
    val rssiDbm: Int,
    val quality: String,
    val ssid: String,
    val frequencyMhz: Int,
    val linkSpeedMbps: Int,
    val placementMode: String,
    val timestampEpochMs: Long
)

data class ScanSessionWithPoints(
    @Embedded val session: ScanSessionEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "sessionId"
    )
    val points: List<SignalPointEntity>
)
