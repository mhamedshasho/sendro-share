package com.sendro.share

import java.io.DataInputStream
import java.io.IOException

internal data class IncomingTransferHeader(
    val name: String,
    val size: Long
)

internal fun readIncomingTransferHeader(input: DataInputStream): IncomingTransferHeader =
    readIncomingTransferHeaderOrEof(input) ?: throw java.io.EOFException("No transfer header")

/** Returns null only for clean end-of-stream between complete file records. */
internal fun readIncomingTransferHeaderOrEof(input: DataInputStream): IncomingTransferHeader? {
    val first = input.read()
    if (first < 0) return null
    val lengthTail = ByteArray(3)
    input.readFully(lengthTail)
    val nameLength = (first shl 24) or
        ((lengthTail[0].toInt() and 0xff) shl 16) or
        ((lengthTail[1].toInt() and 0xff) shl 8) or
        (lengthTail[2].toInt() and 0xff)
    if (nameLength !in 1..512) throw IOException("Invalid file name length")

    val nameBytes = ByteArray(nameLength)
    input.readFully(nameBytes)
    val name = try {
        decodeTransferFileName(nameBytes)
    } catch (e: Exception) {
        throw IOException("Invalid UTF-8 file name", e)
    }

    val size = input.readLong()
    if (size < 0) throw IOException("Invalid file size")
    return IncomingTransferHeader(name, size)
}

internal class PairingTokenVault(
    private val lifetimeMillis: Long = DEFAULT_LIFETIME_MILLIS,
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val secureRandom: java.security.SecureRandom = java.security.SecureRandom()
) {
    private var activeSecret: ByteArray? = null
    private var expiresAtMillis: Long = 0L

    init {
        require(lifetimeMillis in 1L..DEFAULT_LIFETIME_MILLIS) {
            "Pairing token lifetime must be between 1 ms and 2 minutes"
        }
    }

    /** Issues a new 256-bit, URL-safe token and invalidates any previous token. */
    @Synchronized
    fun issue(): String {
        clear()
        val secret = ByteArray(TOKEN_BYTES)
        secureRandom.nextBytes(secret)
        activeSecret = secret
        expiresAtMillis = nowMillis() + lifetimeMillis
        return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(secret)
    }

    /** Installs a QR-issued token in the receiver service's own vault. */
    @Synchronized
    fun install(token: String): Boolean {
        val supplied = try {
            java.util.Base64.getUrlDecoder().decode(token)
        } catch (_: IllegalArgumentException) {
            return false
        }
        if (supplied.size != TOKEN_BYTES) return false
        clear()
        activeSecret = supplied.copyOf()
        expiresAtMillis = nowMillis() + lifetimeMillis
        return true
    }

    /** Accepts a token once, only before expiry. Invalid attempts do not consume it. */
    @Synchronized
    fun consume(candidate: String): Boolean {
        val supplied = try {
            java.util.Base64.getUrlDecoder().decode(candidate)
        } catch (_: IllegalArgumentException) {
            return false
        }
        return consumeBytes(supplied)
    }

    /** Constant-time proof-of-possession check used by the transport handshake. */
    @Synchronized
    fun consumeBytes(supplied: ByteArray): Boolean {
        val expected = activeSecret ?: return false
        if (nowMillis() >= expiresAtMillis) {
            clear()
            return false
        }
        if (supplied.size != TOKEN_BYTES || !java.security.MessageDigest.isEqual(expected, supplied)) {
            return false
        }
        clear()
        return true
    }

    @Synchronized
    fun clear() {
        activeSecret?.fill(0)
        activeSecret = null
        expiresAtMillis = 0L
    }

    private companion object {
        const val TOKEN_BYTES = 32
        const val DEFAULT_LIFETIME_MILLIS = 120_000L
    }
}
