package com.sendro.share

import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

internal fun sanitizeIncomingName(name: String): String {
    val candidate = File(name).name.replace(Regex("[^A-Za-z0-9._ -]"), "_").take(120)
    return candidate.takeUnless { it.isBlank() || it == "." || it == ".." } ?: "received_file"
}

internal const val STORAGE_SAFETY_RESERVE_BYTES = 32L * 1024L * 1024L

internal fun canFitIncomingFile(fileSizeBytes: Long, availableBytes: Long): Boolean {
    if (fileSizeBytes < 0 || availableBytes < STORAGE_SAFETY_RESERVE_BYTES) return false
    return fileSizeBytes <= availableBytes - STORAGE_SAFETY_RESERVE_BYTES
}

internal fun encodeTransferFileName(name: String): ByteArray {
    val encoded = name.toByteArray(Charsets.UTF_8)
    require(encoded.isNotEmpty() && encoded.size <= 512) {
        "File name must contain between 1 and 512 UTF-8 bytes"
    }
    return encoded
}

internal fun decodeTransferFileName(bytes: ByteArray): String {
    require(bytes.isNotEmpty() && bytes.size <= 512) {
        "File name must contain between 1 and 512 UTF-8 bytes"
    }
    return Charsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
        .decode(ByteBuffer.wrap(bytes))
        .toString()
}
