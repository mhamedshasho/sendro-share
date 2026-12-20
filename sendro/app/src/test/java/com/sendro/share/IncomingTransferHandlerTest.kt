package com.sendro.share

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException

class IncomingTransferHandlerTest {
    private fun input(name: String = "report.txt", size: Long = 4L): DataInputStream {
        val nameBytes = name.toByteArray(Charsets.UTF_8)
        val bytes = ByteArrayOutputStream().also { buffer ->
            DataOutputStream(buffer).apply {
                writeInt(nameBytes.size)
                write(nameBytes)
                writeLong(size)
                write(byteArrayOf(1, 2, 3, 4))
            }
        }.toByteArray()
        return DataInputStream(ByteArrayInputStream(bytes))
    }

    @Test fun sendsAcceptedAndCompletedResponsesAfterSuccessfulSave() {
        var recorded = false
        val handler = IncomingTransferHandler(
            hasEnoughStorage = { true },
            awaitApproval = { name, size -> name == "report.txt" && size == 4L },
            saveIncoming = { name, size, stream ->
                assertEquals("report.txt", name)
                assertEquals(4L, size)
                assertArrayEquals(byteArrayOf(1, 2, 3, 4), ByteArray(4).also(stream::readFully))
                "report.txt"
            },
            recordTransfer = { direction, name, size ->
                assertEquals("استقبال", direction)
                assertEquals("report.txt", name)
                assertEquals(4L, size)
                recorded = true
            }
        )
        val response = ByteArrayOutputStream()
        assertEquals("report.txt", handler.receive(input(), DataOutputStream(response)))
        assertArrayEquals(byteArrayOf(1, 1), response.toByteArray())
        org.junit.Assert.assertTrue(recorded)
    }

    @Test fun rejectsWhenStorageIsInsufficient() {
        val handler = IncomingTransferHandler(
            hasEnoughStorage = { false },
            awaitApproval = { _, _ -> error("Approval must not be requested") },
            saveIncoming = { _, _, _ -> error("File must not be saved") },
            recordTransfer = { _, _, _ -> error("Transfer must not be recorded") }
        )
        val response = ByteArrayOutputStream()
        assertThrows(IOException::class.java) {
            handler.receive(input(), DataOutputStream(response))
        }
        assertArrayEquals(byteArrayOf(2), response.toByteArray())
    }

    @Test fun rejectsWhenUserDeclines() {
        val handler = IncomingTransferHandler(
            hasEnoughStorage = { true },
            awaitApproval = { _, _ -> false },
            saveIncoming = { _, _, _ -> error("Declined file must not be saved") },
            recordTransfer = { _, _, _ -> error("Declined transfer must not be recorded") }
        )
        val response = ByteArrayOutputStream()
        assertThrows(IOException::class.java) {
            handler.receive(input(), DataOutputStream(response))
        }
        assertArrayEquals(byteArrayOf(0), response.toByteArray())
    }

    @Test fun sendsFailureAcknowledgementWhenPayloadEndsEarly() {
        val headerOnly = ByteArrayOutputStream().also { buffer ->
            DataOutputStream(buffer).apply {
                val name = "report.txt".toByteArray(Charsets.UTF_8)
                writeInt(name.size)
                write(name)
                writeLong(4L)
                write(byteArrayOf(1, 2))
            }
        }.toByteArray()
        val handler = IncomingTransferHandler(
            hasEnoughStorage = { true },
            awaitApproval = { _, _ -> true },
            saveIncoming = { _, _, stream ->
                ByteArray(4).also(stream::readFully)
                "report.txt"
            },
            recordTransfer = { _, _, _ -> error("Incomplete transfer must not be recorded") }
        )
        val response = ByteArrayOutputStream()
        assertThrows(java.io.EOFException::class.java) {
            handler.receive(DataInputStream(ByteArrayInputStream(headerOnly)), DataOutputStream(response))
        }
        assertArrayEquals(byteArrayOf(1, 0), response.toByteArray())
    }
    @Test fun sendsFailureAcknowledgementWhenSavingFails() {
        val handler = IncomingTransferHandler(
            hasEnoughStorage = { true },
            awaitApproval = { _, _ -> true },
            saveIncoming = { _, _, _ -> throw IOException("disk write failed") },
            recordTransfer = { _, _, _ -> error("Failed transfer must not be recorded") }
        )
        val response = ByteArrayOutputStream()
        assertThrows(IOException::class.java) {
            handler.receive(input(), DataOutputStream(response))
        }
        assertArrayEquals(byteArrayOf(1, 0), response.toByteArray())
    }
}
