package com.sendro.share

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException

/**
 * Transport-independent receive handshake shared by Wi-Fi and Bluetooth.
 * Storage, user approval and persistence are injected by the host (Activity or Service).
 */
internal const val DIRECTION_IN = "in"

internal class IncomingTransferHandler(
    private val hasEnoughStorage: (Long) -> Boolean,
    private val awaitApproval: (String, Long) -> Boolean,
    private val saveIncoming: (String, Long, DataInputStream) -> String,
    private val recordTransfer: (String, String, Long) -> Unit
) {
    fun receive(input: DataInputStream, output: DataOutputStream): String =
        receiveNext(input, output) ?: throw java.io.EOFException("No transfer record")

    /** Receives one file record; null means the authenticated peer cleanly ended the batch. */
    fun receiveNext(input: DataInputStream, output: DataOutputStream): String? {
        val header = readIncomingTransferHeaderOrEof(input) ?: return null
        if (!hasEnoughStorage(header.size)) {
            output.writeByte(REJECT_INSUFFICIENT_STORAGE)
            output.flush()
            throw IOException("Not enough storage space for this file")
        }

        if (!awaitApproval(header.name, header.size)) {
            output.writeByte(REJECTED)
            output.flush()
            throw IOException("Receiver declined or approval timed out")
        }

        output.writeByte(ACCEPTED)
        output.flush()
        try {
            val savedName = saveIncoming(header.name, header.size, input)
            recordTransfer(DIRECTION_IN, savedName, header.size)
            output.writeByte(COMPLETED)
            output.flush()
            return savedName
        } catch (e: Exception) {
            try {
                output.writeByte(FAILED)
                output.flush()
            } catch (_: Exception) {
                // The peer may already have disconnected.
            }
            throw e
        }
    }

    private companion object {
        const val REJECTED = 0
        const val ACCEPTED = 1
        const val REJECT_INSUFFICIENT_STORAGE = 2
        const val COMPLETED = 1
        const val FAILED = 0
    }
}
