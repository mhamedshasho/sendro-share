package com.sendro.share

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.io.IOException
import java.util.concurrent.atomic.AtomicReference

class AuthenticatedSessionCryptoTest {
    @Test fun clientAndServerDeriveSameSessionKeyAndConsumeTokenOnce() {
        val token = AuthenticatedSessionCrypto.newPairingToken()
        val clientToServer = PipedInputStream(4096)
        val serverInput = DataInputStream(clientToServer)
        val clientOutput = DataOutputStream(PipedOutputStream(clientToServer))
        val serverToClient = PipedInputStream(4096)
        val clientInput = DataInputStream(serverToClient)
        val serverOutput = DataOutputStream(PipedOutputStream(serverToClient))
        val serverKey = AtomicReference<AuthenticatedSessionCrypto.SessionKeys>()
        val serverFailure = AtomicReference<Throwable>()
        var consumed = false

        val server = Thread {
            try {
                serverKey.set(AuthenticatedSessionCrypto.serverHandshake(
                    serverInput, serverOutput, token
                ) { candidate ->
                    val valid = !consumed && candidate.contentEquals(token)
                    if (valid) consumed = true
                    valid
                })
            } catch (failure: Throwable) {
                serverFailure.set(failure)
            }
        }
        server.start()
        val clientKey = AuthenticatedSessionCrypto.clientHandshake(clientInput, clientOutput, token)
        server.join(5_000)

        assertFalse("server handshake thread should finish", server.isAlive)
        serverFailure.get()?.let { throw AssertionError("server handshake failed", it) }
        assertArrayEquals(serverKey.get().key, clientKey.key)
        assertTrue(consumed)
    }

    @Test fun savedRoomCredentialAuthenticatesAmongCandidatesAndDerivesStableRoomKey() {
        val roomCredential = AuthenticatedSessionCrypto.newPairingToken()
        val unrelatedQrCredential = AuthenticatedSessionCrypto.newPairingToken()
        val clientToServer = PipedInputStream(4096)
        val serverInput = DataInputStream(clientToServer)
        val clientOutput = DataOutputStream(PipedOutputStream(clientToServer))
        val serverToClient = PipedInputStream(4096)
        val clientInput = DataInputStream(serverToClient)
        val serverOutput = DataOutputStream(PipedOutputStream(serverToClient))
        val serverResult = AtomicReference<AuthenticatedSessionCrypto.ServerHandshakeResult>()
        val serverFailure = AtomicReference<Throwable>()

        val server = Thread {
            try {
                serverResult.set(AuthenticatedSessionCrypto.serverHandshakeWithCandidates(
                    serverInput, serverOutput, listOf(unrelatedQrCredential, roomCredential)
                ) { candidate -> candidate.contentEquals(roomCredential) })
            } catch (failure: Throwable) { serverFailure.set(failure) }
        }
        server.start()
        val clientSession = AuthenticatedSessionCrypto.clientHandshake(clientInput, clientOutput, roomCredential)
        server.join(5_000)

        assertFalse("server handshake thread should finish", server.isAlive)
        serverFailure.get()?.let { throw AssertionError("server handshake failed", it) }
        val serverResultValue = serverResult.get()
        assertArrayEquals(clientSession.key, serverResultValue.session.key)
        assertArrayEquals(roomCredential, serverResultValue.credentialUsed)
        val clientRoomKey = AuthenticatedSessionCrypto.derivePairingCredential(clientSession.key)
        val serverRoomKey = AuthenticatedSessionCrypto.derivePairingCredential(serverResultValue.session.key)
        assertArrayEquals(clientRoomKey, serverRoomKey)
        assertFalse("room credential must differ from the transient session AES key", clientRoomKey.contentEquals(clientSession.key))
    }

    @Test fun encryptedFramesRoundTripAndSequenceIsBoundToAuthentication() {
        val key = ByteArray(32) { it.toByte() }
        val payload = "SENDRO encrypted payload".toByteArray()
        val bytes = java.io.ByteArrayOutputStream()
        AuthenticatedSessionCrypto.writeFrame(DataOutputStream(bytes), key, 0L, 0, payload)

        val decoded = AuthenticatedSessionCrypto.readFrame(
            DataInputStream(bytes.toByteArray().inputStream()), key, 0L, 0
        )
        assertArrayEquals(payload, decoded)
        assertThrows(IOException::class.java) {
            AuthenticatedSessionCrypto.readFrame(
                DataInputStream(bytes.toByteArray().inputStream()), key, 1L, 0
            )
        }
    }

    @Test fun modifiedCiphertextIsRejected() {
        val key = ByteArray(32) { (it * 3).toByte() }
        val bytes = java.io.ByteArrayOutputStream()
        AuthenticatedSessionCrypto.writeFrame(
            DataOutputStream(bytes), key, 7L, 1, byteArrayOf(1, 2, 3, 4)
        )
        val tampered = bytes.toByteArray()
        tampered[tampered.lastIndex] = (tampered.last().toInt() xor 1).toByte()

        assertThrows(IOException::class.java) {
            AuthenticatedSessionCrypto.readFrame(
                DataInputStream(tampered.inputStream()), key, 7L, 1
            )
        }
    }

    @Test fun oppositeDirectionsUseDifferentNonceSpaces() {
        val key = ByteArray(32) { 0x5A.toByte() }
        val clientFrame = java.io.ByteArrayOutputStream()
        val serverFrame = java.io.ByteArrayOutputStream()
        AuthenticatedSessionCrypto.writeFrame(DataOutputStream(clientFrame), key, 0L, 0, byteArrayOf(9))
        AuthenticatedSessionCrypto.writeFrame(DataOutputStream(serverFrame), key, 0L, 1, byteArrayOf(9))
        assertFalse(clientFrame.toByteArray().contentEquals(serverFrame.toByteArray()))
    }

    @Test fun rejectsOversizedFramesBeforeWriting() {
        assertThrows(IOException::class.java) {
            AuthenticatedSessionCrypto.writeFrame(
                DataOutputStream(java.io.ByteArrayOutputStream()),
                ByteArray(32), 0L, 0, ByteArray(65 * 1024)
            )
        }
    }
}
