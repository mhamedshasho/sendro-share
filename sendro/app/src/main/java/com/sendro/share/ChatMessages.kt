package com.sendro.share

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import java.util.UUID

internal const val CHAT_RECORD_PREFIX = "SENDRO_CHAT_V1_"
internal const val MAX_CHAT_MESSAGE_BYTES = 4096
internal const val MAX_CHAT_HISTORY_ITEMS = 100
internal const val CHAT_MESSAGE_RECEIVED_MARKER = "__SENDRO_CHAT_MESSAGE_RECEIVED__"

internal fun chatHistoryFile(filesDirectory: File, roomId: String?): File {
    val safeRoomId = roomId?.takeIf { it.matches(Regex("[0-9a-f]{64}")) }
    return if (safeRoomId == null) File(filesDirectory, "sendro-chat-v1.bin")
    else File(filesDirectory, "sendro-chat-room-$safeRoomId.bin")
}

internal enum class ChatDirection { OUTGOING, INCOMING }

internal data class ChatMessage(
    val timestampMillis: Long,
    val direction: ChatDirection,
    val text: String
)

internal fun isChatMessageRecord(name: String): Boolean {
    if (!name.startsWith(CHAT_RECORD_PREFIX) || !name.endsWith(".txt")) return false
    val identifier = name.removePrefix(CHAT_RECORD_PREFIX).removeSuffix(".txt")
    if (identifier.length != 36) return false
    return try { UUID.fromString(identifier).toString().equals(identifier, ignoreCase = true) }
    catch (_: IllegalArgumentException) { false }
}

/** Creates an ordinary text-file record that older SENDRO builds can still receive as a .txt file. */
internal fun createChatMessageRecord(cacheDirectory: File, text: String): File {
    val bytes = encodeChatText(text)
    if (bytes.isEmpty() || bytes.size > MAX_CHAT_MESSAGE_BYTES || text.isBlank()) {
        throw IllegalArgumentException("Message must contain 1–4096 UTF-8 bytes")
    }
    if (!cacheDirectory.exists() && !cacheDirectory.mkdirs()) throw IOException("Could not prepare message cache")
    val record = File(cacheDirectory, "$CHAT_RECORD_PREFIX${UUID.randomUUID()}.txt")
    record.outputStream().use { it.write(bytes) }
    bytes.fill(0)
    return record
}

internal fun readVerifiedChatMessage(input: DataInputStream, size: Long): String {
    if (size !in 1L..MAX_CHAT_MESSAGE_BYTES.toLong()) throw IOException("Invalid SENDRO message size")
    val expectedDigest = ByteArray(32)
    input.readFully(expectedDigest)
    val payload = ByteArray(size.toInt())
    input.readFully(payload)
    val actualDigest = MessageDigest.getInstance("SHA-256").digest(payload)
    if (!MessageDigest.isEqual(expectedDigest, actualDigest)) {
        payload.fill(0)
        throw IOException("Message integrity check failed")
    }
    return try {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(payload))
            .toString()
            .also { if (it.isBlank()) throw IOException("Message cannot be empty") }
    } catch (e: java.nio.charset.CharacterCodingException) {
        throw IOException("Message is not valid UTF-8", e)
    } finally {
        payload.fill(0)
        expectedDigest.fill(0)
        actualDigest.fill(0)
    }
}

private fun encodeChatText(text: String): ByteArray {
    return try {
        val encoded = Charsets.UTF_8.newEncoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .encode(java.nio.CharBuffer.wrap(text))
        ByteArray(encoded.remaining()).also(encoded::get)
    } catch (e: java.nio.charset.CharacterCodingException) {
        throw IllegalArgumentException("Message contains invalid Unicode", e)
    }
}

/** App-private, bounded, replace-on-write chat history shared by the Activity and receiver service. */
internal class ChatMessageRepository(private val file: File) {
    @Synchronized
    fun load(): List<ChatMessage> {
        if (!file.isFile || file.length() > MAX_HISTORY_FILE_BYTES) return emptyList()
        return try {
            DataInputStream(file.inputStream().buffered()).use { input ->
                if (input.readInt() != MAGIC || input.readInt() != VERSION) return emptyList()
                val count = input.readInt()
                if (count !in 0..MAX_CHAT_HISTORY_ITEMS) return emptyList()
                buildList(count) {
                    repeat(count) {
                        val timestamp = input.readLong()
                        val direction = ChatDirection.entries.getOrNull(input.readUnsignedByte())
                            ?: throw IOException("Invalid chat direction")
                        val length = input.readInt()
                        if (length !in 1..MAX_CHAT_MESSAGE_BYTES) throw IOException("Invalid chat record length")
                        val bytes = ByteArray(length)
                        input.readFully(bytes)
                        val text = try {
                            Charsets.UTF_8.newDecoder()
                                .onMalformedInput(CodingErrorAction.REPORT)
                                .onUnmappableCharacter(CodingErrorAction.REPORT)
                                .decode(ByteBuffer.wrap(bytes)).toString()
                        } finally { bytes.fill(0) }
                        add(ChatMessage(timestamp, direction, text))
                    }
                }.also { if (input.read() != -1) throw IOException("Unexpected chat history data") }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    @Synchronized
    fun append(direction: ChatDirection, text: String, timestampMillis: Long = System.currentTimeMillis()) {
        val bytes = encodeChatText(text)
        require(bytes.isNotEmpty() && bytes.size <= MAX_CHAT_MESSAGE_BYTES && text.isNotBlank()) {
            "Message must contain 1–4096 UTF-8 bytes"
        }
        val updated = (load() + ChatMessage(timestampMillis, direction, text)).takeLast(MAX_CHAT_HISTORY_ITEMS)
        file.parentFile?.let { if (!it.exists() && !it.mkdirs()) throw IOException("Could not create chat storage") }
        val temporary = File(file.parentFile, "${file.name}.tmp")
        try {
            DataOutputStream(temporary.outputStream().buffered()).use { output ->
                output.writeInt(MAGIC)
                output.writeInt(VERSION)
                output.writeInt(updated.size)
                updated.forEach { message ->
                    val content = encodeChatText(message.text)
                    output.writeLong(message.timestampMillis)
                    output.writeByte(message.direction.ordinal)
                    output.writeInt(content.size)
                    output.write(content)
                    content.fill(0)
                }
                output.flush()
            }
            try {
                java.nio.file.Files.move(
                    temporary.toPath(), file.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE
                )
            } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                java.nio.file.Files.move(temporary.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            bytes.fill(0)
            if (temporary.exists()) temporary.delete()
        }
    }

    private companion object {
        const val MAGIC = 0x53434D31
        const val VERSION = 1
        const val MAX_HISTORY_FILE_BYTES = 512 * 1024L
    }
}
