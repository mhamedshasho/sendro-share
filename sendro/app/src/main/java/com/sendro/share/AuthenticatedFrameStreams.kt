package com.sendro.share

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * Presents authenticated SENDRO frames as ordinary byte streams so the existing
 * transfer protocol can be migrated without changing its file/header semantics.
 * The handshake must finish before these wrappers are constructed.
 */
internal class AuthenticatedFrameOutputStream(
    private val output: DataOutputStream,
    private val key: ByteArray,
    private val direction: Int
) : OutputStream() {
    private var sequence = 0L
    private var closed = false

    @Synchronized
    override fun write(value: Int) {
        write(byteArrayOf(value.toByte()))
    }

    @Synchronized
    override fun write(buffer: ByteArray, offset: Int, length: Int) {
        check(!closed) { "Secure stream is closed" }
        if (offset < 0 || length < 0 || offset > buffer.size - length) throw IndexOutOfBoundsException()
        var cursor = offset
        var remaining = length
        while (remaining > 0) {
            val count = minOf(remaining, MAX_PLAINTEXT_FRAME)
            val frame = buffer.copyOfRange(cursor, cursor + count)
            AuthenticatedSessionCrypto.writeFrame(output, key, sequence, direction, frame)
            sequence = nextSequence(sequence)
            cursor += count
            remaining -= count
        }
    }

    @Synchronized
    override fun flush() {
        check(!closed) { "Secure stream is closed" }
        output.flush()
    }

    @Synchronized
    override fun close() {
        if (!closed) {
            closed = true
            output.flush()
        }
    }

    private fun nextSequence(value: Long): Long {
        if (value == Long.MAX_VALUE) throw IOException("Secure frame sequence exhausted")
        return value + 1
    }

    private companion object { const val MAX_PLAINTEXT_FRAME = 64 * 1024 }
}

internal class AuthenticatedFrameInputStream(
    private val input: DataInputStream,
    private val key: ByteArray,
    private val direction: Int
) : InputStream() {
    private var sequence = 0L
    private var currentFrame = ByteArray(0)
    private var cursor = 0
    private var closed = false

    @Synchronized
    override fun read(): Int {
        val one = ByteArray(1)
        val count = read(one, 0, 1)
        return if (count < 0) -1 else one[0].toInt() and 0xff
    }

    @Synchronized
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        check(!closed) { "Secure stream is closed" }
        if (offset < 0 || length < 0 || offset > buffer.size - length) throw IndexOutOfBoundsException()
        if (length == 0) return 0
        while (cursor >= currentFrame.size) {
            currentFrame = try {
                AuthenticatedSessionCrypto.readFrame(input, key, sequence, direction)
            } catch (failure: IOException) {
                if (failure.message == "Missing secure frame") return -1
                throw failure
            }
            if (sequence == Long.MAX_VALUE) throw IOException("Secure frame sequence exhausted")
            sequence++
            cursor = 0
            // Empty authenticated records carry no stream bytes; skip them iteratively.
        }
        val count = minOf(length, currentFrame.size - cursor)
        currentFrame.copyInto(buffer, offset, cursor, cursor + count)
        cursor += count
        return count
    }

    @Synchronized
    override fun available(): Int = currentFrame.size - cursor

    @Synchronized
    override fun close() {
        closed = true
        currentFrame.fill(0)
        currentFrame = ByteArray(0)
    }
}
