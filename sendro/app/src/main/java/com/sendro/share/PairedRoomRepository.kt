package com.sendro.share

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.security.KeyStore
import java.security.MessageDigest
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal data class PairedRoom(
    val id: String,
    val name: String,
    val host: String,
    val port: Int,
    val transport: String,
    val credential: String,
    val wifiDirectPeerAddress: String? = null,
    val lastUsedMillis: Long = System.currentTimeMillis()
) {
    fun credentialBytes(): ByteArray = try {
        Base64.getUrlDecoder().decode(credential)
    } catch (e: IllegalArgumentException) {
        throw IOException("Invalid paired-room credential", e)
    }
}

/** Encrypted, app-private paired-room state. Room credentials never enter QR codes or logs. */
internal class PairedRoomRepository(context: Context) {
    private val file = AtomicFile(File(context.applicationContext.filesDir, FILE_NAME))
    private val lock = file.baseFile.absolutePath.intern()

    fun load(): List<PairedRoom> = synchronized(lock) { readRooms() }

    fun findByCredential(candidate: ByteArray): PairedRoom? = synchronized(lock) {
        readRooms().firstOrNull { room ->
            val stored = try { room.credentialBytes() } catch (_: Exception) { return@firstOrNull false }
            try { MessageDigest.isEqual(stored, candidate) } finally { stored.fill(0) }
        }
    }

    fun upsert(
        credentialBytes: ByteArray,
        name: String,
        host: String,
        port: Int,
        transport: String,
        wifiDirectPeerAddress: String? = null
    ): PairedRoom = synchronized(lock) {
        require(credentialBytes.size == CREDENTIAL_BYTES) { "Room credential must be 256 bits" }
        require(port in 1..65535) { "Invalid room port" }
        require(transport == "direct" || transport == "wifi") { "Invalid room transport" }
        val normalizedHost = validateHost(host)
        val id = MessageDigest.getInstance("SHA-256").digest(credentialBytes).toHex()
        val room = PairedRoom(
            id = id,
            name = name.trim().take(MAX_NAME_CHARS).ifBlank { "SENDRO device" },
            host = normalizedHost,
            port = port,
            transport = transport,
            credential = Base64.getUrlEncoder().withoutPadding().encodeToString(credentialBytes),
            wifiDirectPeerAddress = wifiDirectPeerAddress?.takeIf(::isValidMac),
            lastUsedMillis = System.currentTimeMillis()
        )
        val rooms = readRooms().filterNot { it.id == id }.toMutableList()
        if (rooms.size >= MAX_ROOMS) throw IOException("Paired-room limit reached; forget a room before pairing another device")
        rooms.add(0, room)
        writeRooms(rooms)
        room
    }

    fun remove(id: String) = synchronized(lock) {
        writeRooms(readRooms().filterNot { it.id == id })
    }

    private fun validateHost(host: String): String {
        val address = try { InetAddress.getByName(host) } catch (e: Exception) {
            throw IllegalArgumentException("Room address must be an IP address", e)
        }
        require(address.hostAddress == host || address.hostAddress.equals(host, ignoreCase = true)) {
            "Room address must be a literal IP address"
        }
        require(!address.isAnyLocalAddress && !address.isLoopbackAddress && !address.isMulticastAddress) {
            "Invalid room address"
        }
        return address.hostAddress
    }

    private fun readRooms(): List<PairedRoom> {
        if (!file.baseFile.isFile) return emptyList()
        return try {
            val raw = file.openRead().use { it.readBytes() }
            DataInputStream(ByteArrayInputStream(raw)).use { input ->
                if (input.readInt() != OUTER_MAGIC || input.readInt() != VERSION) return emptyList()
                val ivLength = input.readInt()
                if (ivLength != GCM_IV_BYTES) return emptyList()
                val iv = ByteArray(ivLength).also(input::readFully)
                val cipherLength = input.readInt()
                if (cipherLength !in 16..MAX_CIPHERTEXT_BYTES) return emptyList()
                val ciphertext = ByteArray(cipherLength).also(input::readFully)
                if (input.read() != -1) return emptyList()
                val plaintext = Cipher.getInstance("AES/GCM/NoPadding").run {
                    init(Cipher.DECRYPT_MODE, encryptionKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
                    updateAAD(AAD)
                    doFinal(ciphertext)
                }
                try { decodeRooms(plaintext) } finally {
                    raw.fill(0)
                    iv.fill(0)
                    ciphertext.fill(0)
                    plaintext.fill(0)
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun writeRooms(rooms: List<PairedRoom>) {
        val plaintext = encodeRooms(rooms)
        val iv = ByteArray(GCM_IV_BYTES)
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, encryptionKey())
            cipher.updateAAD(AAD)
            val ciphertext = cipher.doFinal(plaintext)
            val output = ByteArrayOutputStream().also { buffer ->
                DataOutputStream(buffer).use { out ->
                    out.writeInt(OUTER_MAGIC)
                    out.writeInt(VERSION)
                    out.writeInt(cipher.iv.size)
                    out.write(cipher.iv)
                    out.writeInt(ciphertext.size)
                    out.write(ciphertext)
                }
            }.toByteArray()
            try {
                val stream = file.startWrite()
                try {
                    stream.write(output)
                    file.finishWrite(stream)
                } catch (e: Exception) {
                    file.failWrite(stream)
                    throw IOException("Could not save paired rooms", e)
                }
            } catch (e: Exception) {
                throw IOException("Could not save paired rooms", e)
            } finally {
                output.fill(0)
                ciphertext.fill(0)
            }
        } finally {
            plaintext.fill(0)
            iv.fill(0)
        }
    }

    private fun encodeRooms(rooms: List<PairedRoom>): ByteArray = ByteArrayOutputStream().also { buffer ->
        DataOutputStream(buffer).use { out ->
            out.writeInt(INNER_MAGIC)
            out.writeInt(VERSION)
            out.writeInt(rooms.size.coerceAtMost(MAX_ROOMS))
            rooms.take(MAX_ROOMS).forEach { room ->
                out.writeBoundedString(room.id, 64)
                out.writeBoundedString(room.name, MAX_NAME_BYTES)
                out.writeBoundedString(room.host, MAX_HOST_BYTES)
                out.writeInt(room.port)
                out.writeBoundedString(room.transport, 16)
                out.writeBoundedString(room.credential, 64)
                out.writeBoundedString(room.wifiDirectPeerAddress.orEmpty(), 32)
                out.writeLong(room.lastUsedMillis)
            }
        }
    }.toByteArray()

    private fun decodeRooms(bytes: ByteArray): List<PairedRoom> = DataInputStream(ByteArrayInputStream(bytes)).use { input ->
        if (input.readInt() != INNER_MAGIC || input.readInt() != VERSION) return emptyList()
        val count = input.readInt()
        if (count !in 0..MAX_ROOMS) return emptyList()
        val rooms = buildList(count) {
            repeat(count) {
                val id = input.readBoundedString(64)
                val name = input.readBoundedString(MAX_NAME_BYTES)
                val host = input.readBoundedString(MAX_HOST_BYTES)
                val port = input.readInt()
                val transport = input.readBoundedString(16)
                val credential = input.readBoundedString(64)
                val p2pAddress = input.readBoundedString(32).ifBlank { null }
                val lastUsed = input.readLong()
                val secret = try { Base64.getUrlDecoder().decode(credential) } catch (_: Exception) { ByteArray(0) }
                val valid = secret.size == CREDENTIAL_BYTES && port in 1..65535 &&
                    (transport == "direct" || transport == "wifi") && id.matches(Regex("[0-9a-f]{64}"))
                try {
                    if (valid) add(PairedRoom(id, name, host, port, transport, credential, p2pAddress, lastUsed))
                } finally { secret.fill(0) }
            }
        }
        if (input.read() != -1) emptyList() else rooms
    }

    private fun encryptionKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setRandomizedEncryptionRequired(true)
                    .build()
            )
            generateKey()
        }
    }

    private fun isValidMac(address: String): Boolean =
        address.matches(Regex("(?i)[0-9a-f]{2}(:[0-9a-f]{2}){5}"))

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    private fun DataOutputStream.writeBoundedString(value: String, maxBytes: Int) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        if (bytes.size > maxBytes) throw IOException("Paired room field exceeds limit")
        writeInt(bytes.size)
        write(bytes)
        bytes.fill(0)
    }

    private fun DataInputStream.readBoundedString(maxBytes: Int): String {
        val length = readInt()
        if (length !in 0..maxBytes) throw IOException("Invalid paired room field length")
        val bytes = ByteArray(length).also(::readFully)
        return try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
                .decode(java.nio.ByteBuffer.wrap(bytes)).toString()
        } catch (e: java.nio.charset.CharacterCodingException) {
            throw IOException("Invalid paired room text", e)
        } finally { bytes.fill(0) }
    }

    private companion object {
        const val FILE_NAME = "sendro-paired-rooms-v1.bin"
        const val KEY_ALIAS = "sendro-paired-rooms-v1"
        const val OUTER_MAGIC = 0x53445231
        const val INNER_MAGIC = 0x53445232
        const val VERSION = 1
        const val CREDENTIAL_BYTES = 32
        const val GCM_IV_BYTES = 12
        const val GCM_TAG_BITS = 128
        const val MAX_ROOMS = 100
        const val MAX_NAME_CHARS = 80
        const val MAX_NAME_BYTES = 256
        const val MAX_HOST_BYTES = 100
        const val MAX_CIPHERTEXT_BYTES = 128 * 1024
        val AAD = "SENDRO-paired-rooms-v1".toByteArray(Charsets.US_ASCII)
    }
}
