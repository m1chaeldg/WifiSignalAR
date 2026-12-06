package com.kodersoft.ar

import com.kodersoft.domain.model.DevicePose
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentLinkedQueue

sealed interface AnchorCommand {
    data class Create(
        val pointId: Long,
        val worldX: Float,
        val worldY: Float,
        val worldZ: Float
    ) : AnchorCommand

    data class Detach(val pointId: Long) : AnchorCommand
    data object DetachAll : AnchorCommand
}

/**
 * Thread-safe bridge between the 60fps ARCore GL render thread and ScannerViewModel.
 * Streams live 6-DoF ARCore poses and queues world-locked ARCore Anchor creation/detachment
 * so dropped Wi-Fi signal markers stay physically glued to their capture location in the room.
 */
class ArCoreSessionBridge {

    private val _arCorePose = MutableStateFlow<DevicePose?>(null)
    val arCorePose: StateFlow<DevicePose?> = _arCorePose.asStateFlow()

    private val _anchorPositions = MutableStateFlow<Map<Long, Triple<Float, Float, Float>>>(emptyMap())
    val anchorPositions: StateFlow<Map<Long, Triple<Float, Float, Float>>> = _anchorPositions.asStateFlow()

    private val commandQueue = ConcurrentLinkedQueue<AnchorCommand>()

    fun requestCreateAnchor(pointId: Long, worldX: Float, worldY: Float, worldZ: Float) {
        commandQueue.offer(AnchorCommand.Create(pointId, worldX, worldY, worldZ))
    }

    fun requestDetachAnchor(pointId: Long) {
        commandQueue.offer(AnchorCommand.Detach(pointId))
    }

    fun requestDetachAllAnchors() {
        commandQueue.clear()
        commandQueue.offer(AnchorCommand.DetachAll)
    }

    fun drainCommands(consumer: (AnchorCommand) -> Unit) {
        while (true) {
            val cmd = commandQueue.poll() ?: break
            consumer(cmd)
        }
    }

    fun publishPose(pose: DevicePose) {
        _arCorePose.value = pose
    }

    fun publishAnchorPositions(updated: Map<Long, Triple<Float, Float, Float>>) {
        _anchorPositions.value = updated
    }

    fun clearArCoreSession() {
        commandQueue.clear()
        _arCorePose.value = null
        _anchorPositions.value = emptyMap()
    }
}
