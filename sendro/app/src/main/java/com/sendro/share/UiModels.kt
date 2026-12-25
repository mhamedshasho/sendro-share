package com.sendro.share

import java.io.File

internal enum class NearbyKind { NEARBY, DIRECT }

internal data class NearbyDevice(
    val key: String,
    val name: String,
    val kind: NearbyKind,
    val host: String,
    val port: Int,
    val directAddress: String? = null,
    val savedPeer: SavedPeer? = null,
    val directDevice: android.net.wifi.p2p.WifiP2pDevice? = null
)

internal enum class SendPhase { IDLE, CONNECTING, SENDING, COMPLETE, FAILED, CLOSED }

internal data class SendFileStatus(val name: String, val size: Long, val state: String)

internal data class SendUiState(
    val phase: SendPhase = SendPhase.IDLE,
    val targetName: String = "",
    val transport: String = "",
    val isNewPair: Boolean = false,
    val currentIndex: Int = -1,
    val currentTotal: Int = 0,
    val currentName: String = "",
    val currentSize: Long = 0L,
    val sentBytes: Long = 0L,
    val speed: Long = 0L,
    val completedCount: Int = 0,
    val batchDone: Int = 0,
    val message: String? = null,
    val files: List<SendFileStatus> = emptyList()
) {
    val connected: Boolean get() = phase == SendPhase.SENDING || phase == SendPhase.COMPLETE
    val progress: Float
        get() = when (phase) {
            SendPhase.COMPLETE -> 1f
            SendPhase.SENDING -> if (currentTotal > 0) {
                (completedCount + if (currentSize > 0) sentBytes.toFloat() / currentSize else 0f) / currentTotal
            } else 0f
            else -> 0f
        }.coerceIn(0f, 1f)
}

internal data class ReceiveTransfer(
    val peer: String,
    val fileName: String,
    val index: Int,
    val total: Int,
    val bytes: Long,
    val size: Long,
    val pending: Boolean,
    val speed: Long = 0L,
    val completed: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis()
) {
    val progress: Float get() = if (completed) 1f else if (size > 0) (bytes.toFloat() / size).coerceIn(0f, 1f) else 0f
}

internal data class IncomingRequest(
    val id: Long,
    val kind: String,
    val peer: String,
    val fileName: String,
    val size: Long
)

internal data class PendingSend(val target: NearbyDevice, val files: List<File>)
