package com.sendro.share

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException

class AuthenticatedFrameStreamsTest {
    @Test fun dataStreamsPreservePrimitiveAndByteArraySemanticsAcrossFrames() {
        val key = ByteArray(32) { (it + 11).toByte() }
        val raw = ByteArrayOutputStream()
        val secureOutput = AuthenticatedFrameOutputStream(DataOutputStream(raw), key, 0)
        val dataOutput = DataOutputStream(secureOutput)
        val payload = ByteArray(150_000) { (it % 251).toByte() }
        dataOutput.writeInt(0x53454E44)
        dataOutput.writeUTF("SENDRO secure stream")
        dataOutput.write(payload)
        dataOutput.flush()

        val secureInput = AuthenticatedFrameInputStream(
            DataInputStream(ByteArrayInputStream(raw.toByteArray())), key, 0
        )
        val dataInput = DataInputStream(secureInput)
        assertEquals(0x53454E44, dataInput.readInt())
        assertEquals("SENDRO secure stream", dataInput.readUTF())
        val decoded = ByteArray(payload.size)
        dataInput.readFully(decoded)
        assertArrayEquals(payload, decoded)
        assertEquals(-1, dataInput.read())
    }

    @Test fun truncatedSecureFrameIsNotReportedAsCleanEof() {
        val key = ByteArray(32) { 3 }
        val raw = ByteArrayOutputStream()
        AuthenticatedSessionCrypto.writeFrame(DataOutputStream(raw), key, 0L, 1, byteArrayOf(1, 2, 3))
        val truncated = raw.toByteArray().copyOf(raw.size() - 2)
        val secureInput = AuthenticatedFrameInputStream(
            DataInputStream(ByteArrayInputStream(truncated)), key, 1
        )
        try {
            secureInput.read()
            throw AssertionError("truncated authenticated frame must fail")
        } catch (_: EOFException) {
            assertTrue(true)
        } catch (e: java.io.IOException) {
            assertTrue(e.message.orEmpty().contains("Truncated"))
        }
    }
}
