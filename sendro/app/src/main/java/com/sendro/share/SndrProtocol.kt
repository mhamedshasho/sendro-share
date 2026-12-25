package com.sendro.share

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * SENDRO v3 "tap to connect" session protocol.
 *
 * The receiver listens on TCP. The sender connects and performs a hello exchange:
 *  - MODE_NEW_PAIR: the receiver asks its user to accept the device (SHAREit-style
 *    "X wants to connect"), then hands over a random 256-bit pairing secret encrypted
 *    with a key derived from an ephemeral ECDH (P-256) exchange. Both sides save it as
 *    a "saved room" so later sessions connect with one tap and no prompt.
 *  - MODE_RESUME: the sender proves possession of the saved pairing secret with an
 *    HMAC. The receiver never re-prompts, but still approves every file.
 *
 * Every session key is derived from fresh ephemeral ECDH values, so recorded traffic
 * cannot be decrypted later even if a pairing secret leaks. All file data, names and
 * control messages travel inside AES-256-GCM frames (see [AuthenticatedSessionCrypto]).
 */
internal object SndrProtocol {
    val MAGIC = byteArrayOf(0x53, 0x4E, 0x44, 0x52) // "SNDR"
    const val VERSION = 3
    const val MODE_NEW_PAIR = 1
    const val MODE_RESUME = 2

    const val STATUS_OK = 1
    const val STATUS_DECLINED = 2
    const val STATUS_UNKNOWN_DEVICE = 3
    const val STATUS_REJECTED = 4
    const val STATUS_BUSY = 5

    const val DEVICE_ID_BYTES = 16
    const val NONCE_BYTES = 32
    const val SECRET_BYTES = 32
    const val PROOF_BYTES = 32
    const val GCM_NONCE_BYTES = 12
    const val GCM_TAG_BYTES = 16
    const val MAX_NAME_BYTES = 64
    const val MAX_PUBLIC_KEY_BYTES = 256

    // Control opcodes inside the authenticated byte stream.
    const val OP_FILE = 0x10
    const val OP_BATCH_END = 0x11
    const val OP_KEEP_ALIVE = 0x12
    const val OP_CLOSE = 0x13

    private val random = SecureRandom()
    private val WRAP_CONTEXT = "SENDRO-v3-wrap-secret".toByteArray(Charsets.US_ASCII)

    fun randomBytes(count: Int): ByteArray = ByteArray(count).also(random::nextBytes)

    fun newDeviceId(): String = randomBytes(DEVICE_ID_BYTES).joinToString("") { "%02x".format(it) }

    fun deviceIdBytes(hex: String): ByteArray? {
        if (hex.length != DEVICE_ID_BYTES * 2) return null
        return ByteArray(DEVICE_ID_BYTES) { index ->
            hex.substring(index * 2, index * 2 + 2).toIntOrNull(16)?.toByte() ?: return null
        }
    }

    fun encodeName(name: String): ByteArray {
        val cleaned = name.replace(Regex("[\\p{Cntrl}]"), "").trim().ifBlank { "SENDRO device" }
        var bytes = cleaned.toByteArray(Charsets.UTF_8)
        if (bytes.size > MAX_NAME_BYTES) {
            var text = cleaned
            while (text.isNotEmpty() && text.toByteArray(Charsets.UTF_8).size > MAX_NAME_BYTES) {
                text = text.dropLast(1)
            }
            bytes = text.toByteArray(Charsets.UTF_8)
        }
        return bytes
    }

    fun hmac(key: ByteArray, label: String, vararg parts: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        mac.update(label.toByteArray(Charsets.US_ASCII))
        parts.forEach(mac::update)
        return mac.doFinal()
    }

    /** RFC 5869 HKDF-SHA256 with fixed-length output. */
    fun hkdf(ikm: ByteArray, salt: ByteArray, info: String, length: Int = 32): ByteArray {
        val prk = Mac.getInstance("HmacSHA256").run {
            init(SecretKeySpec(salt, "HmacSHA256"))
            doFinal(ikm)
        }
        val hmac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(prk, "HmacSHA256")) }
        hmac.update(info.toByteArray(Charsets.US_ASCII))
        hmac.update(1.toByte())
        return hmac.doFinal().copyOf(length)
    }

    fun newKeyPair(): KeyPair =
        KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1"), random) }.generateKeyPair()

    fun encodePublicKey(key: PublicKey): ByteArray = key.encoded

    fun decodePublicKey(bytes: ByteArray): PublicKey =
        KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(bytes))

    fun sharedSecret(privateKey: PrivateKey, peerPublic: PublicKey): ByteArray =
        KeyAgreement.getInstance("ECDH").run {
            init(privateKey)
            doPhase(peerPublic, true)
            generateSecret()
        }

    fun seal(key: ByteArray, aad: ByteArray, plaintext: ByteArray): Pair<ByteArray, ByteArray> {
        val nonce = randomBytes(GCM_NONCE_BYTES)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
        cipher.updateAAD(aad)
        return nonce to cipher.doFinal(plaintext)
    }

    @Throws(IOException::class)
    fun open(key: ByteArray, aad: ByteArray, nonce: ByteArray, ciphertext: ByteArray): ByteArray {
        if (nonce.size != GCM_NONCE_BYTES) throw IOException("Invalid wrapped-secret nonce")
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
            cipher.updateAAD(aad)
            cipher.doFinal(ciphertext)
        } catch (e: Exception) {
            throw IOException("Pairing secret could not be verified", e)
        }
    }

    /** Sender-side hello. [knownSecret] non-null requests MODE_RESUME. */
    @Throws(IOException::class)
    fun clientHello(
        input: DataInputStream,
        output: DataOutputStream,
        selfDeviceId: String,
        selfName: String,
        knownSecret: ByteArray?
    ): SndrHandshakeResult {
        val selfId = deviceIdBytes(selfDeviceId) ?: throw IOException("Invalid local device id")
        if (knownSecret != null && knownSecret.size != SECRET_BYTES) throw IOException("Invalid saved pairing secret")
        val keyPair = newKeyPair()
        val publicKey = encodePublicKey(keyPair.public)
        val clientNonce = randomBytes(NONCE_BYTES)
        val nameBytes = encodeName(selfName)
        val mode = if (knownSecret != null) MODE_RESUME else MODE_NEW_PAIR

        val transcript = ByteArrayOutputStream().apply {
            write(mode); write(selfId)
            write((nameBytes.size ushr 8) and 0xff); write(nameBytes.size and 0xff)
            write(nameBytes); write(clientNonce)
            write((publicKey.size ushr 8) and 0xff); write(publicKey.size and 0xff)
            write(publicKey)
        }.toByteArray()

        output.write(MAGIC)
        output.writeByte(VERSION)
        output.write(transcript)
        if (knownSecret != null) output.write(hmac(knownSecret, RESUME_CLIENT_LABEL, transcript))
        output.flush()

        val status = readStatus(input)
        when (status) {
            STATUS_UNKNOWN_DEVICE -> return SndrHandshakeResult.UnknownDevice
            STATUS_REJECTED -> return SndrHandshakeResult.Rejected
            STATUS_DECLINED -> return SndrHandshakeResult.Declined
            STATUS_BUSY -> return SndrHandshakeResult.Busy
            STATUS_OK -> Unit
            else -> throw IOException("Receiver rejected the connection (status $status)")
        }

        val serverId = readExact(input, DEVICE_ID_BYTES)
        val serverName = String(readName(input), Charsets.UTF_8)
        val serverNonce = readExact(input, NONCE_BYTES)
        val serverPublic = readPublicKey(input)
        val keys = deriveKeys(keyPair.private, serverPublic, clientNonce, serverNonce)

        val serverTranscript = ByteArrayOutputStream().apply {
            write(transcript); write(serverNonce)
            write((serverPublic.size ushr 8) and 0xff); write(serverPublic.size and 0xff)
            write(serverPublic)
        }
        var wrapNonce: ByteArray? = null
        var wrapped: ByteArray? = null
        if (mode == MODE_NEW_PAIR) {
            wrapNonce = readExact(input, GCM_NONCE_BYTES)
            wrapped = readExact(input, SECRET_BYTES + GCM_TAG_BYTES)
            serverTranscript.write(wrapNonce); serverTranscript.write(wrapped)
        }
        val proof = readExact(input, PROOF_BYTES)
        val proofKey = newSecretKey(mode, knownSecret, keys.proof)
        val expected = hmac(proofKey, if (mode == MODE_NEW_PAIR) SERVER_LABEL_NEW else SERVER_LABEL_RESUME, serverTranscript.toByteArray())
        if (!MessageDigest.isEqual(expected, proof)) throw IOException("Receiver authentication failed")

        val newSecret: ByteArray? = if (mode == MODE_NEW_PAIR) {
            open(keys.wrap, WRAP_CONTEXT, wrapNonce ?: throw IOException("Missing wrapped secret"), wrapped ?: throw IOException("Missing wrapped secret"))
                .also { if (it.size != SECRET_BYTES) throw IOException("Invalid pairing secret length") }
        } else null
        return SndrHandshakeResult.Ok(
            sessionKey = keys.session,
            peerId = serverId.joinToString("") { "%02x".format(it) },
            peerName = serverName.ifBlank { "SENDRO device" },
            newPairingSecret = newSecret
        )
    }

    private fun newSecretKey(mode: Int, knownSecret: ByteArray?, proofKey: ByteArray): ByteArray =
        if (mode == MODE_NEW_PAIR) proofKey else knownSecret ?: throw IOException("Missing pairing secret")

    /** Receiver-side hello. Must be called after the sender has sent [MAGIC]. */
    @Throws(IOException::class)
    fun serverHello(
        input: DataInputStream,
        output: DataOutputStream,
        selfDeviceId: String,
        selfName: String,
        findSecret: (String) -> ByteArray?,
        approveNewDevice: (peerId: String, peerName: String) -> Boolean,
        saveNewDevice: (peerId: String, peerName: String, secret: ByteArray) -> Unit,
        busy: Boolean = false
    ): SndrHandshakeResult {
        val selfId = deviceIdBytes(selfDeviceId) ?: throw IOException("Invalid local device id")
        val version = input.readUnsignedByte()
        if (version != VERSION) throw IOException("Unsupported SENDRO protocol version")
        val mode = input.readUnsignedByte()
        if (mode != MODE_NEW_PAIR && mode != MODE_RESUME) throw IOException("Unknown pairing mode")
        val peerIdBytes = readExact(input, DEVICE_ID_BYTES)
        val peerNameBytes = readName(input)
        val peerName = String(peerNameBytes, Charsets.UTF_8).ifBlank { "SENDRO device" }
        val clientNonce = readExact(input, NONCE_BYTES)
        val clientPublic = readPublicKey(input)
        val transcript = ByteArrayOutputStream().apply {
            write(mode); write(peerIdBytes)
            write((peerNameBytes.size ushr 8) and 0xff); write(peerNameBytes.size and 0xff)
            write(peerNameBytes); write(clientNonce)
            write((clientPublic.size ushr 8) and 0xff); write(clientPublic.size and 0xff)
            write(clientPublic)
        }.toByteArray()
        val peerId = peerIdBytes.joinToString("") { "%02x".format(it) }

        if (busy) {
            writeStatus(output, STATUS_BUSY)
            return SndrHandshakeResult.Busy
        }

        var savedSecret: ByteArray? = null
        if (mode == MODE_RESUME) {
            val stored = findSecret(peerId)
            if (stored == null || stored.size != SECRET_BYTES) {
                writeStatus(output, STATUS_UNKNOWN_DEVICE)
                return SndrHandshakeResult.UnknownDevice
            }
            val proof = readExact(input, PROOF_BYTES)
            if (!MessageDigest.isEqual(hmac(stored, RESUME_CLIENT_LABEL, transcript), proof)) {
                writeStatus(output, STATUS_REJECTED)
                return SndrHandshakeResult.Rejected
            }
            savedSecret = stored
        } else {
            if (!approveNewDevice(peerId, peerName)) {
                writeStatus(output, STATUS_DECLINED)
                return SndrHandshakeResult.Declined
            }
            savedSecret = randomBytes(SECRET_BYTES)
        }

        val keyPair = newKeyPair()
        val publicKey = encodePublicKey(keyPair.public)
        val serverNonce = randomBytes(NONCE_BYTES)
        val keys = deriveKeys(keyPair.private, clientPublic, clientNonce, serverNonce)
        val serverTranscript = ByteArrayOutputStream().apply {
            write(transcript); write(serverNonce)
            write((publicKey.size ushr 8) and 0xff); write(publicKey.size and 0xff)
            write(publicKey)
        }
        var wrapNonce: ByteArray? = null
        var wrapped: ByteArray? = null
        if (mode == MODE_NEW_PAIR) {
            val sealed = seal(keys.wrap, WRAP_CONTEXT, savedSecret)
            wrapNonce = sealed.first
            wrapped = sealed.second
            serverTranscript.write(wrapNonce); serverTranscript.write(wrapped)
        }
        val proofKey = if (mode == MODE_NEW_PAIR) keys.proof else savedSecret
        val proof = hmac(proofKey, if (mode == MODE_NEW_PAIR) SERVER_LABEL_NEW else SERVER_LABEL_RESUME, serverTranscript.toByteArray())

        writeStatus(output, STATUS_OK)
        output.write(selfId)
        val nameBytes = encodeName(selfName)
        output.write((nameBytes.size ushr 8) and 0xff); output.write(nameBytes.size and 0xff); output.write(nameBytes)
        output.write(serverNonce)
        output.write((publicKey.size ushr 8) and 0xff); output.write(publicKey.size and 0xff); output.write(publicKey)
        if (wrapNonce != null && wrapped != null) { output.write(wrapNonce); output.write(wrapped) }
        output.write(proof)
        output.flush()

        if (mode == MODE_NEW_PAIR) saveNewDevice(peerId, peerName, savedSecret)
        return SndrHandshakeResult.Ok(
            sessionKey = keys.session,
            peerId = peerId,
            peerName = peerName,
            newPairingSecret = if (mode == MODE_NEW_PAIR) savedSecret else null
        )
    }

    private data class DerivedKeys(val session: ByteArray, val wrap: ByteArray, val proof: ByteArray)

    private fun deriveKeys(privateKey: PrivateKey, peerPublicBytes: ByteArray, clientNonce: ByteArray, serverNonce: ByteArray): DerivedKeys {
        val peerPublic = try { decodePublicKey(peerPublicBytes) } catch (e: Exception) {
            throw IOException("Invalid peer key", e)
        }
        val shared = sharedSecret(privateKey, peerPublic)
        val salt = clientNonce + serverNonce
        return try {
            DerivedKeys(
                session = hkdf(shared, salt, "SENDRO-v3-session"),
                wrap = hkdf(shared, salt, "SENDRO-v3-wrap"),
                proof = hkdf(shared, salt, "SENDRO-v3-proof")
            )
        } finally {
            shared.fill(0)
        }
    }

    private fun writeStatus(output: DataOutputStream, status: Int) {
        output.write(MAGIC)
        output.writeByte(VERSION)
        output.writeByte(status)
        output.flush()
    }

    private fun readStatus(input: DataInputStream): Int {
        val magic = readExact(input, MAGIC.size)
        if (!magic.contentEquals(MAGIC)) throw IOException("Not a SENDRO receiver")
        if (input.readUnsignedByte() != VERSION) throw IOException("Unsupported SENDRO protocol version")
        return input.readUnsignedByte()
    }

    private fun readPublicKey(input: DataInputStream): ByteArray {
        val length = (input.readUnsignedByte() shl 8) or input.readUnsignedByte()
        if (length !in 32..MAX_PUBLIC_KEY_BYTES) throw IOException("Invalid peer key length")
        return readExact(input, length)
    }

    private fun readName(input: DataInputStream): ByteArray {
        val length = (input.readUnsignedByte() shl 8) or input.readUnsignedByte()
        if (length !in 0..MAX_NAME_BYTES) throw IOException("Invalid device name length")
        return readExact(input, length)
    }

    private fun readExact(input: DataInputStream, count: Int): ByteArray {
        if (count < 0 || count > MAX_PUBLIC_KEY_BYTES + 64) throw IOException("Invalid field length")
        val bytes = ByteArray(count)
        try { input.readFully(bytes) } catch (e: java.io.EOFException) { throw IOException("Connection ended during pairing", e) }
        return bytes
    }

    private const val RESUME_CLIENT_LABEL = "SENDRO-v3-resume-client"
    private const val SERVER_LABEL_NEW = "SENDRO-v3-server-new"
    private const val SERVER_LABEL_RESUME = "SENDRO-v3-server-resume"
}

internal sealed class SndrHandshakeResult {
    data class Ok(
        val sessionKey: ByteArray,
        val peerId: String,
        val peerName: String,
        val newPairingSecret: ByteArray?
    ) : SndrHandshakeResult()
    object UnknownDevice : SndrHandshakeResult()
    object Rejected : SndrHandshakeResult()
    object Declined : SndrHandshakeResult()
    object Busy : SndrHandshakeResult()
}
