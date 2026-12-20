package com.sendro.share

import java.io.DataInputStream
import java.io.IOException

internal data class IncomingTransferHeader(
    val name: String,
    val size: Long
)

internal fun readIncomingTransferHeader(input: DataInputStream): IncomingTransferHeader {
    val nameLength = input.readInt()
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
