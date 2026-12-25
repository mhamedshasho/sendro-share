package com.sendro.share

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException

/**
 * Transport-independent receive handshake shared by Wi-Fi and Bluetooth.
 * Storage, user approval and persistence are injected by the host (Activity or Service).
 */
internal class IncomingTransferHandler(
    private val hasEnoughStorage: (Long) -> Boolean,
    private val awaitApproval: (String, Long) -> Boolean,
    private val saveIncoming: (String, Long, DataInputStream) -> String,
    private val recordTransfer: (String, String, Long) -> Unit,
    private val receiveChatMessage: (String) -> Unit = {},
    private val supportChatMessages: Boolean = true
) {
    fun receive(input: DataInputStream, output: DataOutputStream): String =
        receiveNext(input, output) ?: throw java.io.EOFException("No transfer record")

    /** Receives one file record; null means the authenticated peer cleanly ended the batch. */
    fun receiveNext(input: DataInputStream, output: DataOutputStream): String? {
        val header = readIncomingTransferHeaderOrEof(input) ?: return null
        val isChatMessage = supportChatMessages && isChatMessageRecord(header.name)
        if (isChatMessage && header.size !in 1L..MAX_CHAT_MESSAGE_BYTES.toLong()) {
            output.writeByte(REJECTED)
            output.flush()
            throw IOException("Invalid SENDRO message size")
        }
        if (!isChatMessage && !hasEnoughStorage(header.size)) {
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
            val savedName = if (isChatMessage) {
                receiveChatMessage(readVerifiedChatMessage(input, header.size))
                CHAT_MESSAGE_RECEIVED_MARKER
            } else {
                saveIncoming(header.name, header.size, input).also { recordTransfer("استقبال", it, header.size) }
            }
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
