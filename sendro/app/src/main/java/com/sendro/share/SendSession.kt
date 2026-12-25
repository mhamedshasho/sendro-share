package com.sendro.share

import android.content.Context
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

internal enum class PeerKind { NEARBY, DIRECT, QR }

internal data class PeerTarget(
    val kind: PeerKind,
    val host: String,
    val port: Int,
    val displayName: String,
    val directAddress: String? = null,
    val qrToken: String? = null,
    val savedPeer: SavedPeer? = null
)

internal data class SendCallbacks(
    val onConnected: (peerName: String, isNewPair: Boolean, transport: String) -> Unit,
    val onFileStarted: (index: Int, total: Int, name: String, size: Long) -> Unit,
    val onProgress: (sent: Long, total: Long, speedBytesPerSecond: Long) -> Unit,
    val onFileDone: (name: String, sizeBytes: Long) -> Unit,
    val onBatchComplete: (count: Int) -> Unit,
    val onFinished: (message: String?, cancelled: Boolean) -> Unit
)

/**
 * One outgoing connection to a receiver. The connection stays open after each batch,
 * so "Add more files" reuses the same encrypted session like SHAREit does.
 * QR sessions keep the v2 single-batch handshake and close when finished.
 */
internal class SendSession(
    context: Context,
    private val target: PeerTarget,
    private val bindDirectNetwork: ((Socket) -> Unit)?,
    private val recordTransfer: (name: String, size: Long) -> Unit,
    initialFiles: List<File>,
    private val callbacks: SendCallbacks
) {
    private sealed class Outgoing {
        data class FileItem(val file: File, val index: Int, val total: Int) : Outgoing()
        data class EndBatch(val count: Int) : Outgoing()
        object Close : Outgoing()
    }

    private val appContext = context.applicationContext
    private val peerStore = PeerStore(appContext)
    private val queue = LinkedBlockingQueue<Outgoing>()
    private val cancelled = AtomicBoolean(false)
    @Volatile private var socket: Socket? = null
    @Volatile private var connected = false
    private val thread = Thread({ run() }, "SENDRO-Send")

    init { addBatch(initialFiles) }

    fun start() = thread.start()

    fun isConnected(): Boolean = connected && !cancelled.get()

    fun addBatch(files: List<File>) {
        if (files.isEmpty()) return
        files.forEachIndexed { index, file -> queue.put(Outgoing.FileItem(file, index, files.size)) }
        queue.put(Outgoing.EndBatch(files.size))
    }

    fun finish() {
        if (!connected) { cancel(); return }
        queue.offer(Outgoing.Close)
    }

    fun cancel() {
        if (cancelled.compareAndSet(false, true)) {
            try { socket?.close() } catch (_: Exception) { }
        }
    }

    private fun run() {
        var message: String? = null
        try {
            if (target.kind == PeerKind.QR) runLegacyQr()
            else runTapConnect()
        } catch (e: Exception) {
            if (!cancelled.get()) message = e.localizedMessage ?: "Connection failed"
        } finally {
            connected = false
            try { socket?.close() } catch (_: Exception) { }
            socket = null
            callbacks.onFinished(message, cancelled.get())
        }
    }

    // ---------------------------------------------------------------- tap-to-connect

    private fun runTapConnect() {
        val deviceId = DeviceIdentity.id(appContext)
        val deviceName = DeviceIdentity.name(appContext)
        var knownSecret = target.savedPeer?.secretBytes()
        var attempt = 0
        var result: SndrHandshakeResult.Ok
        while (true) {
            val client = connect()
            val rawIn = DataInputStream(BufferedInputStream(client.getInputStream()))
            val rawOut = DataOutputStream(BufferedOutputStream(client.getOutputStream()))
            when (val handshake = SndrProtocol.clientHello(rawIn, rawOut, deviceId, deviceName, knownSecret)) {
                is SndrHandshakeResult.Ok -> {
                    result = handshake
                    val secureOut = DataOutputStream(AuthenticatedFrameOutputStream(rawOut, handshake.sessionKey, 0))
                    val secureIn = DataInputStream(AuthenticatedFrameInputStream(rawIn, handshake.sessionKey, 1))
                    rememberPeer(handshake)
                    connected = true
                    callbacks.onConnected(
                        handshake.peerName,
                        handshake.newPairingSecret != null,
                        if (target.kind == PeerKind.DIRECT) "Wi-Fi Direct" else "Wi-Fi"
                    )
                    try { pump(secureOut, secureIn, legacy = false) } finally { handshake.sessionKey.fill(0) }
                    return
                }
                SndrHandshakeResult.Declined -> throw IOException("The other device declined the connection")
                SndrHandshakeResult.Busy -> throw IOException("The other device is busy. Try again in a moment")
                SndrHandshakeResult.UnknownDevice, SndrHandshakeResult.Rejected -> {
                    try { client.close() } catch (_: Exception) { }
                    socket = null
                    attempt++
                    if (attempt > 1 || cancelled.get()) throw IOException("The other device could not verify this saved connection")
                    knownSecret = null // Fall back to a first-time pairing request (receiver must approve).
                }
            }
        }
    }

    private fun rememberPeer(result: SndrHandshakeResult.Ok) {
        val existing = peerStore.findById(result.peerId) ?: target.savedPeer?.takeIf { it.deviceId == result.peerId }
        val secret = result.newPairingSecret?.let(::encodePeerSecret) ?: existing?.secret
        if (secret == null) return
        peerStore.upsert(
            SavedPeer(
                deviceId = result.peerId,
                name = result.peerName,
                secret = secret,
                lastHost = target.host,
                lastPort = target.port,
                directAddress = target.directAddress ?: existing?.directAddress,
                lastSeen = System.currentTimeMillis(),
                transfers = existing?.transfers ?: 0
            )
        )
    }

    // ---------------------------------------------------------------- legacy QR

    private fun runLegacyQr() {
        val tokenText = target.qrToken ?: throw IOException("Scan the receiver QR code first")
        val tokenBytes = try { Base64.getUrlDecoder().decode(tokenText) } catch (e: Exception) {
            throw IOException("The QR pairing data is invalid", e)
        }
        val client = connect()
        val rawIn = DataInputStream(BufferedInputStream(client.getInputStream()))
        val rawOut = DataOutputStream(BufferedOutputStream(client.getOutputStream()))
        val session = AuthenticatedSessionCrypto.clientHandshake(rawIn, rawOut, tokenBytes)
        tokenBytes.fill(0)
        connected = true
        callbacks.onConnected(target.displayName, true, "QR code")
        try {
            val secureOut = DataOutputStream(AuthenticatedFrameOutputStream(rawOut, session.key, 0))
            val secureIn = DataInputStream(AuthenticatedFrameInputStream(rawIn, session.key, 1))
            pump(secureOut, secureIn, legacy = true)
        } finally {
            session.key.fill(0)
        }
    }

    // ---------------------------------------------------------------- shared

    private fun pump(out: DataOutputStream, input: DataInputStream, legacy: Boolean) {
        var batchCount = 0
        while (!cancelled.get()) {
            val item = if (legacy) queue.poll(LEGACY_POLL_MS, TimeUnit.MILLISECONDS)
                else queue.poll(KEEP_ALIVE_INTERVAL_MS, TimeUnit.MILLISECONDS)
            when (item) {
                null -> if (!legacy) { out.writeByte(SndrProtocol.OP_KEEP_ALIVE); out.flush() }
                is Outgoing.FileItem -> { sendFile(item, out, input, legacy); batchCount++ }
                is Outgoing.EndBatch -> {
                    if (!legacy) { out.writeByte(SndrProtocol.OP_BATCH_END); out.flush() }
                    callbacks.onBatchComplete(batchCount)
                    batchCount = 0
                }
                Outgoing.Close -> {
                    if (!legacy) { out.writeByte(SndrProtocol.OP_CLOSE); out.flush() }
                    return
                }
            }
        }
        throw IOException("Transfer cancelled")
    }

    private fun sendFile(item: Outgoing.FileItem, out: DataOutputStream, input: DataInputStream, legacy: Boolean) {
        val file = item.file
        val nameBytes = try {
            encodeTransferFileName(file.name)
        } catch (e: IllegalArgumentException) {
            throw IOException("File name is too long or invalid: ${file.name}", e)
        }
        val total = file.length()
        if (total < 0) throw IOException("Could not determine the size of ${file.name}")
        checkCancelled()
        callbacks.onFileStarted(item.index, item.total, file.name, total)

        if (legacy) {
            out.writeInt(nameBytes.size); out.write(nameBytes); out.writeLong(total)
        } else {
            out.writeByte(SndrProtocol.OP_FILE)
            out.writeInt(nameBytes.size); out.write(nameBytes); out.writeLong(total)
            out.writeInt(item.index); out.writeInt(item.total)
        }
        out.flush()
        when (input.readUnsignedByte()) {
            1 -> Unit
            2 -> throw IOException("The receiver does not have enough free storage")
            else -> throw IOException("The receiver declined ${file.name}")
        }
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { stream ->
            val buffer = ByteArray(64 * 1024)
            var remaining = total
            while (remaining > 0) {
                checkCancelled()
                val count = stream.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                if (count < 0) throw IOException("The file changed during transfer")
                digest.update(buffer, 0, count)
                remaining -= count
            }
        }
        checkCancelled()
        out.write(digest.digest())
        var sent = 0L
        val startedAt = System.nanoTime()
        FileInputStream(file).use { stream ->
            val buffer = ByteArray(64 * 1024)
            var remaining = total
            while (remaining > 0) {
                checkCancelled()
                val count = stream.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                if (count < 0) throw IOException("The file changed during transfer")
                out.write(buffer, 0, count)
                sent += count
                remaining -= count
                val elapsed = ((System.nanoTime() - startedAt) / 1_000_000_000.0).coerceAtLeast(0.001)
                callbacks.onProgress(sent, total, (sent / elapsed).toLong())
            }
        }
        out.flush()
        if (input.readUnsignedByte() != 1) throw IOException("The receiver could not save or verify ${file.name}")
        callbacks.onFileDone(file.name, total)
        recordTransfer(file.name, total)
    }

    private fun connect(): Socket {
        val client = Socket()
        socket = client
        try {
            if (target.kind == PeerKind.DIRECT) {
                bindDirectNetwork?.invoke(client) ?: throw IOException("Wi-Fi Direct is not ready")
            }
            checkCancelled()
            client.tcpNoDelay = true
            client.soTimeout = READ_TIMEOUT_MS.toInt()
            client.connect(InetSocketAddress(target.host, target.port), CONNECT_TIMEOUT_MS.toInt())
            return client
        } catch (e: Exception) {
            try { client.close() } catch (_: Exception) { }
            if (cancelled.get()) throw IOException("Transfer cancelled")
            throw IOException(if (target.kind == PeerKind.DIRECT) "Could not reach the device over Wi-Fi Direct" else "Could not reach ${target.displayName}", e)
        }
    }

    private fun checkCancelled() {
        if (cancelled.get()) throw IOException("Transfer cancelled")
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 10_000L
        const val READ_TIMEOUT_MS = 5L * 60L * 1000L
        const val KEEP_ALIVE_INTERVAL_MS = 15_000L
        const val LEGACY_POLL_MS = 1_000L
    }
}
