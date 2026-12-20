package com.sendro.share

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.IOException
import java.security.MessageDigest

class IncomingPayloadTest {
    private fun sha256(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(bytes)

    @Test fun copiesPayloadWhenDigestMatches() {
        val payload = byteArrayOf(10, 20, 30, 40)
        val output = ByteArrayOutputStream()
        copyAndVerifyIncomingPayload(DataInputStream(ByteArrayInputStream(payload)), output, payload.size.toLong(), sha256(payload))
        assertArrayEquals(payload, output.toByteArray())
    }

    @Test fun rejectsPayloadWhenDigestDoesNotMatch() {
        val payload = byteArrayOf(10, 20, 30, 40)
        val output = ByteArrayOutputStream()
        assertThrows(IOException::class.java) {
            copyAndVerifyIncomingPayload(DataInputStream(ByteArrayInputStream(payload)), output, payload.size.toLong(), sha256(byteArrayOf(1, 2, 3, 4)))
        }
    }

    @Test fun rejectsPayloadThatEndsBeforeDeclaredSize() {
        val payload = byteArrayOf(10, 20)
        val output = ByteArrayOutputStream()
        assertThrows(IOException::class.java) {
            copyAndVerifyIncomingPayload(DataInputStream(ByteArrayInputStream(payload)), output, 4L, sha256(byteArrayOf(10, 20, 30, 40)))
        }
    }

    @Test fun acceptsEmptyFileWithEmptyContentDigest() {
        val output = ByteArrayOutputStream()
        copyAndVerifyIncomingPayload(
            DataInputStream(ByteArrayInputStream(byteArrayOf())),
            output,
            0L,
            sha256(byteArrayOf())
        )
        assertArrayEquals(byteArrayOf(), output.toByteArray())
    }

    @Test fun rejectsNegativeDeclaredSize() {
        assertThrows(IOException::class.java) {
            copyAndVerifyIncomingPayload(
                DataInputStream(ByteArrayInputStream(byteArrayOf())),
                ByteArrayOutputStream(),
                -1L,
                sha256(byteArrayOf())
            )
        }
    }

    @Test fun copiesPayloadLargerThanBufferAcrossMultipleReads() {
        val payload = ByteArray(200 * 1024) { index -> (index * 31).toByte() }
        val output = ByteArrayOutputStream()

        copyAndVerifyIncomingPayload(
            DataInputStream(ByteArrayInputStream(payload)),
            output,
            payload.size.toLong(),
            sha256(payload)
        )

        assertArrayEquals(payload, output.toByteArray())
    }

    @Test fun continuesWhenInputTemporarilyReturnsZeroBytes() {
        val payload = byteArrayOf(5, 10, 15, 20)
        val source = object : ByteArrayInputStream(payload) {
            private var returnZero = true

            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                if (returnZero) {
                    returnZero = false
                    return 0
                }
                return super.read(buffer, offset, length)
            }
        }
        val output = ByteArrayOutputStream()

        copyAndVerifyIncomingPayload(
            DataInputStream(source),
            output,
            payload.size.toLong(),
            sha256(payload)
        )

        assertArrayEquals(payload, output.toByteArray())
    }

    @Test fun rejectsDigestWithWrongLength() {
        assertThrows(IOException::class.java) {
            copyAndVerifyIncomingPayload(DataInputStream(ByteArrayInputStream(byteArrayOf())), ByteArrayOutputStream(), 0L, byteArrayOf(1, 2))
        }
    }
}
