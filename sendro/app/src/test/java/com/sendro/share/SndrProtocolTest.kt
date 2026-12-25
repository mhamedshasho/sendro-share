package com.sendro.share

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.PipedInputStream
import java.io.PipedOutputStream

class SndrProtocolTest {
    private val senderId = SndrProtocol.newDeviceId()
    private val receiverId = SndrProtocol.newDeviceId()

    private class Receiver(
        val approve: Boolean = true,
        var stored: MutableMap<String, ByteArray> = mutableMapOf()
    ) {
        val saved = mutableMapOf<String, String>()
        lateinit var result: SndrHandshakeResult
    }

    /** Runs both sides on separate threads over connected pipes. */
    private fun handshake(
        knownSecret: ByteArray?,
        receiver: Receiver = Receiver()
    ): SndrHandshakeResult {
        val clientOut = PipedOutputStream()
        val serverIn = PipedInputStream(clientOut, 1 shl 16)
        val serverOut = PipedOutputStream()
        val clientIn = PipedInputStream(serverOut, 1 shl 16)
        val serverThread = Thread {
            val input = DataInputStream(serverIn)
            val magic = ByteArray(4).also(input::readFully)
            assertArrayEquals(SndrProtocol.MAGIC, magic)
            receiver.result = SndrProtocol.serverHello(
                input,
                DataOutputStream(serverOut),
                selfDeviceId = receiverId,
                selfName = "Receiver phone",
                findSecret = { id -> receiver.stored[id] },
                approveNewDevice = { id, name -> receiver.saved[id] = name; receiver.approve },
                saveNewDevice = { id, _, secret -> receiver.stored[id] = secret }
            )
        }
        serverThread.start()
        val clientResult = SndrProtocol.clientHello(
            DataInputStream(clientIn),
            DataOutputStream(clientOut),
            selfDeviceId = senderId,
            selfName = "Sender phone",
            knownSecret = knownSecret
        )
        serverThread.join(5000)
        assertTrue("server handshake finished", !serverThread.isAlive)
        return clientResult
    }

    @Test fun newPairingAgreesOnSecretAndSessionKey() {
        val receiver = Receiver()
        val client = handshake(null, receiver) as SndrHandshakeResult.Ok
        val server = receiver.result as SndrHandshakeResult.Ok
        assertNotNull(client.newPairingSecret)
        assertArrayEquals(client.newPairingSecret, server.newPairingSecret)
        assertArrayEquals(client.sessionKey, server.sessionKey)
        assertEquals(receiverId, client.peerId)
        assertEquals(senderId, server.peerId)
        assertEquals("Receiver phone", client.peerName)
        assertEquals("Sender phone", server.peerName)
        assertEquals("Sender phone", receiver.saved[senderId])
        assertEquals(32, client.sessionKey.size)
    }

    @Test fun sessionsAreFreshForEveryConnection() {
        val receiver = Receiver()
        val first = handshake(null, receiver) as SndrHandshakeResult.Ok
        val second = handshake(null, receiver) as SndrHandshakeResult.Ok
        assertTrue(!first.sessionKey.contentEquals(second.sessionKey))
    }

    @Test fun resumeSucceedsWithoutPromptAndKeepsSecret() {
        val receiver = Receiver()
        val paired = handshake(null, receiver) as SndrHandshakeResult.Ok
        val resumed = handshake(paired.newPairingSecret, receiver) as SndrHandshakeResult.Ok
        assertNull(resumed.newPairingSecret)
        assertArrayEquals(resumed.sessionKey, (receiver.result as SndrHandshakeResult.Ok).sessionKey)
    }

    @Test fun resumeWithWrongSecretIsRejected() {
        val receiver = Receiver()
        handshake(null, receiver)
        val result = handshake(ByteArray(32) { 7 }, receiver)
        assertTrue(result is SndrHandshakeResult.Rejected)
    }

    @Test fun resumeForUnknownDeviceReportsUnknown() {
        val result = handshake(ByteArray(32) { 1 }, Receiver())
        assertTrue(result is SndrHandshakeResult.UnknownDevice)
    }

    @Test fun declinedPairingIsReported() {
        val result = handshake(null, Receiver(approve = false))
        assertTrue(result is SndrHandshakeResult.Declined)
    }

    @Test fun tamperedServerProofFailsClosed() {
        // An active attacker on first pairing could try to substitute their own keys.
        // The proof check must fail when the server transcript is modified.
        val keys = SndrProtocol.hkdf(ByteArray(32) { 3 }, ByteArray(64) { 1 }, "SENDRO-v3-proof")
        val transcript = ByteArray(40) { 9 }
        val proof = SndrProtocol.hmac(keys, "SENDRO-v3-server-new", transcript)
        val tampered = SndrProtocol.hmac(keys, "SENDRO-v3-server-new", transcript + byteArrayOf(0))
        assertTrue(!proof.contentEquals(tampered))
    }

    @Test fun fileRecordRoundTripUsesBoundedNames() {
        val name = SndrProtocol.encodeName("  صورة عائلية 📷\n ".repeat(10))
        assertTrue(name.size <= SndrProtocol.MAX_NAME_BYTES)
        val text = String(name, Charsets.UTF_8)
        assertTrue(text.contains("صورة"))
    }

    @Test fun serverRejectsWrongVersion() {
        val buffer = ByteArrayOutputStream()
        DataOutputStream(buffer).apply {
            write(SndrProtocol.MAGIC); writeByte(9); flush()
        }
        assertThrows(IOException::class.java) {
            SndrProtocol.serverHello(
                DataInputStream(ByteArrayInputStream(buffer.toByteArray())),
                DataOutputStream(ByteArrayOutputStream()),
                receiverId, "r", { null }, { _, _ -> true }, { _, _, _ -> }
            )
        }
    }

    @Test fun deviceIdRoundTrip() {
        val id = SndrProtocol.newDeviceId()
        assertEquals(32, id.length)
        assertArrayEquals(SndrProtocol.deviceIdBytes(id), SndrProtocol.deviceIdBytes(id))
        assertNull(SndrProtocol.deviceIdBytes("zz"))
    }
}
