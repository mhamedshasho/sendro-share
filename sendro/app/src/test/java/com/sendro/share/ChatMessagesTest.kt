package com.sendro.share

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.security.MessageDigest

class ChatMessagesTest {
    private val validName = "${CHAT_RECORD_PREFIX}123e4567-e89b-12d3-a456-426614174000.txt"

    private fun record(name: String, payload: ByteArray, digest: ByteArray = MessageDigest.getInstance("SHA-256").digest(payload)): DataInputStream {
        val bytes = ByteArrayOutputStream().also { buffer ->
            DataOutputStream(buffer).apply {
                val encodedName = name.toByteArray(Charsets.UTF_8)
                writeInt(encodedName.size)
                write(encodedName)
                writeLong(payload.size.toLong())
                write(digest)
                write(payload)
            }
        }.toByteArray()
        return DataInputStream(ByteArrayInputStream(bytes))
    }

    @Test fun messageRecordIsRecognizedAndVerifiedAsUtf8() {
        val text = "مرحبا 👋"
        val bytes = text.toByteArray(Charsets.UTF_8)
        val input = record(validName, bytes)
        val parsed = readIncomingTransferHeaderOrEof(input)!!
        assertTrue(isChatMessageRecord(parsed.name))
        assertEquals(text, readVerifiedChatMessage(input, parsed.size))
    }

    @Test fun incomingMessageUsesApprovalAndDoesNotCreateAFileOrTransferHistoryEntry() {
        val text = "A secure message"
        val payload = text.toByteArray(Charsets.UTF_8)
        val name = validName
        var received: String? = null
        val handler = IncomingTransferHandler(
            hasEnoughStorage = { error("Messages must not require file storage") },
            awaitApproval = { requestName, size -> requestName == name && size == payload.size.toLong() },
            saveIncoming = { _, _, _ -> error("Message must not be saved as a file") },
            recordTransfer = { _, _, _ -> error("Message must not enter file transfer history") },
            receiveChatMessage = { received = it }
        )
        val response = ByteArrayOutputStream()
        assertEquals(CHAT_MESSAGE_RECEIVED_MARKER, handler.receive(record(name, payload), DataOutputStream(response)))
        assertEquals(text, received)
        assertArrayEquals(byteArrayOf(1, 1), response.toByteArray())
    }

    @Test fun invalidMessageDigestIsRejectedAfterApproval() {
        val name = validName
        val payload = "not trusted".toByteArray(Charsets.UTF_8)
        val handler = IncomingTransferHandler(
            hasEnoughStorage = { true },
            awaitApproval = { _, _ -> true },
            saveIncoming = { _, _, _ -> error("Message must not be saved as a file") },
            recordTransfer = { _, _, _ -> error("Invalid message must not be recorded") },
            receiveChatMessage = { error("Invalid message must not be delivered") }
        )
        val badDigest = ByteArray(32) { 0x5A }
        val response = ByteArrayOutputStream()
        assertThrows(IOException::class.java) {
            handler.receive(record(name, payload, badDigest), DataOutputStream(response))
        }
        assertArrayEquals(byteArrayOf(1, 0), response.toByteArray())
    }

    @Test fun disabledChatModeReceivesReservedTextAsAnOrdinaryFile() {
        val payload = "legacy-compatible text".toByteArray(Charsets.UTF_8)
        var savedAsFile = false
        val handler = IncomingTransferHandler(
            hasEnoughStorage = { true },
            awaitApproval = { name, _ -> name == validName },
            saveIncoming = { name, size, input ->
                assertEquals(validName, name)
                input.skipBytes(32)
                input.skipBytes(size.toInt())
                savedAsFile = true
                name
            },
            recordTransfer = { _, _, _ -> },
            receiveChatMessage = { error("File-only transport must not deliver chat") },
            supportChatMessages = false
        )
        val response = ByteArrayOutputStream()
        assertEquals(validName, handler.receive(record(validName, payload), DataOutputStream(response)))
        assertTrue(savedAsFile)
        assertArrayEquals(byteArrayOf(1, 1), response.toByteArray())
    }

    @Test fun arbitraryPrefixedFileNamesAreNotTreatedAsChat() {
        assertFalse(isChatMessageRecord("${CHAT_RECORD_PREFIX}demo.txt"))
        assertFalse(isChatMessageRecord("${CHAT_RECORD_PREFIX}123e4567-e89b-12d3-a456-426614174000.zip"))
    }

    @Test fun repositoryPersistsUnicodeAndKeepsOnlyTheNewestHundred() {
        val directory = Files.createTempDirectory("sendro-chat-test").toFile()
        try {
            val file = File(directory, "chat.bin")
            val repository = ChatMessageRepository(file)
            repository.append(ChatDirection.INCOMING, "مرحبا 👋", 100L)
            repository.append(ChatDirection.OUTGOING, "second", 200L)
            assertEquals(listOf("مرحبا 👋", "second"), repository.load().map { it.text })
            assertEquals(listOf(ChatDirection.INCOMING, ChatDirection.OUTGOING), repository.load().map { it.direction })

            for (index in 0..MAX_CHAT_HISTORY_ITEMS) {
                repository.append(ChatDirection.OUTGOING, "item-$index", index.toLong())
            }
            val capped = repository.load()
            assertEquals(MAX_CHAT_HISTORY_ITEMS, capped.size)
            assertEquals("item-1", capped.first().text)
            assertEquals("item-$MAX_CHAT_HISTORY_ITEMS", capped.last().text)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun messageRecordRejectsBlankAndOversizedText() {
        val directory = Files.createTempDirectory("sendro-chat-record-test").toFile()
        try {
            assertThrows(IllegalArgumentException::class.java) { createChatMessageRecord(directory, "  ") }
            assertThrows(IllegalArgumentException::class.java) {
                createChatMessageRecord(directory, "x".repeat(MAX_CHAT_MESSAGE_BYTES + 1))
            }
            assertFalse(directory.listFiles().orEmpty().any { isChatMessageRecord(it.name) })
        } finally {
            directory.deleteRecursively()
        }
    }
}
