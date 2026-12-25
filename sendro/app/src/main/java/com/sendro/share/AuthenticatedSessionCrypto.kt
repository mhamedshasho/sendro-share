package com.sendro.share

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Cryptographic primitives for the SENDRO v2 authenticated transport.
 *
 * The QR token is a 256-bit, short-lived bearer secret. A successful handshake
 * proves possession of that secret in both directions, then derives a distinct
 * AES-256-GCM session key. Callers must still enforce one-time token consumption
 * on the receiver and must not send file metadata before the handshake succeeds.
 *
 * This class is deliberately transport-agnostic. It is not enabled by the
 * legacy v1 sender/receiver until both ends negotiate v2.
 */
internal object AuthenticatedSessionCrypto {
    private const val VERSION = 2
    private const val TOKEN_BYTES = 32
    private const val NONCE_BYTES = 32
    private const val GCM_NONCE_BYTES = 12
    private const val TAG_BITS = 128
    private const val MAX_FRAME_BYTES = 64 * 1024
    private val random = SecureRandom()

    internal data class SessionKeys(val key: ByteArray)
    internal data class ServerHandshakeResult(val session: SessionKeys, val credentialUsed: ByteArray)

    fun newPairingToken(): ByteArray = ByteArray(TOKEN_BYTES).also(random::nextBytes)

    /** Client-side proof-of-possession handshake. No file data is sent here. */
    @Throws(IOException::class)
    fun clientHandshake(input: DataInputStream, output: DataOutputStream, token: ByteArray): SessionKeys {
        requireToken(token)
        val clientNonce = ByteArray(NONCE_BYTES).also(random::nextBytes)
        output.writeByte(VERSION)
        output.write(clientNonce)
        output.write(mac(token, CLIENT_PROOF, clientNonce))
        output.flush()

        val serverNonce = ByteArray(NONCE_BYTES)
        try {
            input.readFully(serverNonce)
            val proof = ByteArray(32)
            input.readFully(proof)
            val expected = mac(token, SERVER_PROOF, clientNonce, serverNonce)
            if (!MessageDigest.isEqual(expected, proof)) throw IOException("Receiver authentication failed")
        } catch (e: IOException) {
            throw IOException("Authenticated pairing failed", e)
        }
        return SessionKeys(deriveKey(token, clientNonce, serverNonce))
    }

    /** Server-side proof validation. The caller must consume the token exactly once. */
    @Throws(IOException::class)
    fun serverHandshake(
        input: DataInputStream,
        output: DataOutputStream,
        token: ByteArray,
        consumeToken: (ByteArray) -> Boolean
    ): SessionKeys = serverHandshakeWithCandidates(input, output, listOf(token), consumeToken).session

    /** Validates the proof against saved room secrets and the current one-use QR token. */
    @Throws(IOException::class)
    fun serverHandshakeWithCandidates(
        input: DataInputStream,
        output: DataOutputStream,
        credentials: List<ByteArray>,
        acceptCredential: (ByteArray) -> Boolean
    ): ServerHandshakeResult {
        require(credentials.isNotEmpty()) { "At least one pairing credential is required" }
        credentials.forEach(::requireToken)
        val version = try { input.readUnsignedByte() } catch (e: IOException) {
            throw IOException("Missing authenticated handshake", e)
        }
        if (version != VERSION) throw IOException("Unsupported SENDRO protocol version")
        val clientNonce = ByteArray(NONCE_BYTES)
        val suppliedProof = ByteArray(32)
        try {
            input.readFully(clientNonce)
            input.readFully(suppliedProof)
        } catch (e: IOException) {
            throw IOException("Truncated authenticated handshake", e)
        }
        val matches = mutableListOf<ByteArray>()
        credentials.forEach { credential ->
            val expected = mac(credential, CLIENT_PROOF, clientNonce)
            if (MessageDigest.isEqual(expected, suppliedProof)) matches += credential
            expected.fill(0)
        }
        val accepted = matches.firstOrNull(acceptCredential)
            ?: throw IOException("Pairing credential is invalid, expired, or revoked")

        val serverNonce = ByteArray(NONCE_BYTES).also(random::nextBytes)
        output.write(serverNonce)
        output.write(mac(accepted, SERVER_PROOF, clientNonce, serverNonce))
        output.flush()
        return ServerHandshakeResult(
            session = SessionKeys(deriveKey(accepted, clientNonce, serverNonce)),
            credentialUsed = accepted.copyOf()
        )
    }

    /** Separate long-lived room secret; never reuse a framed-session AES key as its own PSK. */
    fun derivePairingCredential(sessionKey: ByteArray): ByteArray {
        requireToken(sessionKey)
        return mac(sessionKey, ROOM_CREDENTIAL_INFO)
    }

    /** Encrypts one bounded frame; sequence numbers are authenticated as AAD. */
    @Throws(IOException::class)
    fun writeFrame(output: DataOutputStream, key: ByteArray, sequence: Long, direction: Int, plaintext: ByteArray) {
        require(key.size == 32)
        require(sequence >= 0)
        require(direction == 0 || direction == 1)
        if (plaintext.size > MAX_FRAME_BYTES) throw IOException("Secure frame exceeds limit")
        val nonce = frameNonce(sequence, direction)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, nonce))
        cipher.updateAAD(frameAad(sequence, direction))
        val encrypted = cipher.doFinal(plaintext)
        output.writeInt(encrypted.size)
        output.write(encrypted)
        output.flush()
    }

    /** Authenticates a bounded frame and rejects truncation, replay and reordering. */
    @Throws(IOException::class)
    fun readFrame(input: DataInputStream, key: ByteArray, expectedSequence: Long, direction: Int): ByteArray {
        require(key.size == 32)
        require(expectedSequence >= 0)
        require(direction == 0 || direction == 1)
        val first = input.read()
        if (first < 0) throw IOException("Missing secure frame")
        val rest = ByteArray(3)
        try { input.readFully(rest) } catch (e: IOException) {
            throw IOException("Truncated secure frame length", e)
        }
        val length = (first shl 24) or
            ((rest[0].toInt() and 0xff) shl 16) or
            ((rest[1].toInt() and 0xff) shl 8) or
            (rest[2].toInt() and 0xff)
        if (length !in 16..(MAX_FRAME_BYTES + 16)) throw IOException("Invalid secure frame length")
        val encrypted = ByteArray(length)
        try { input.readFully(encrypted) } catch (e: IOException) {
            throw IOException("Truncated secure frame", e)
        }
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, frameNonce(expectedSequence, direction)))
            cipher.updateAAD(frameAad(expectedSequence, direction))
            return cipher.doFinal(encrypted)
        } catch (e: Exception) {
            throw IOException("Secure frame authentication failed", e)
        }
    }

    private fun requireToken(token: ByteArray) {
        require(token.size == TOKEN_BYTES) { "Pairing token must be exactly 256 bits" }
    }

    private fun mac(key: ByteArray, label: ByteArray, vararg values: ByteArray): ByteArray {
        val hmac = Mac.getInstance("HmacSHA256")
        hmac.init(SecretKeySpec(key, "HmacSHA256"))
        hmac.update(label)
        values.forEach(hmac::update)
        return hmac.doFinal()
    }

    /** RFC 5869 HKDF-SHA256, fixed 32-byte output. */
    private fun deriveKey(token: ByteArray, clientNonce: ByteArray, serverNonce: ByteArray): ByteArray {
        val salt = clientNonce + serverNonce
        val prk = Mac.getInstance("HmacSHA256").run {
            init(SecretKeySpec(salt, "HmacSHA256"))
            doFinal(token)
        }
        return Mac.getInstance("HmacSHA256").run {
            init(SecretKeySpec(prk, "HmacSHA256"))
            update(SESSION_INFO)
            update(1.toByte())
            doFinal()
        }.copyOf(32)
    }

    private fun frameNonce(sequence: Long, direction: Int): ByteArray =
        byteArrayOf(0, 0, 0, direction.toByte()) +
            ByteArray(8) { index -> (sequence ushr (56 - index * 8)).toByte() }

    private fun frameAad(sequence: Long, direction: Int): ByteArray =
        FRAME_INFO + byteArrayOf(direction.toByte()) +
            ByteArray(8) { index -> (sequence ushr (56 - index * 8)).toByte() }

    private val CLIENT_PROOF = "SENDRO-v2-client-proof".toByteArray(Charsets.US_ASCII)
    private val SERVER_PROOF = "SENDRO-v2-server-proof".toByteArray(Charsets.US_ASCII)
    private val SESSION_INFO = "SENDRO-v2-AES-256-GCM".toByteArray(Charsets.US_ASCII)
    private val ROOM_CREDENTIAL_INFO = "SENDRO-v2-paired-room-credential".toByteArray(Charsets.US_ASCII)
    private val FRAME_INFO = "SENDRO-v2-frame".toByteArray(Charsets.US_ASCII)
}
