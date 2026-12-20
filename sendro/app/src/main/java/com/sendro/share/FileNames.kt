package com.sendro.share

import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

internal fun sanitizeIncomingName(name: String): String {
    // Treat both separator styles as path boundaries, regardless of the sender OS.
    val leafName = name.substringAfterLast('/').substringAfterLast('\\')
    var candidate = leafName
        .replace(Regex("[^\\p{L}\\p{N}._ -]"), "_")
        .trim()
        // Trailing dots/spaces are ambiguous on Windows and can disappear on save.
        .trimEnd('.', ' ')
        .take(120)
        .trimEnd('.', ' ')
    if (candidate.substringBefore('.').uppercase() in WINDOWS_RESERVED_NAMES) {
        candidate = "_$candidate"
    }
    return candidate.takeUnless { it.isBlank() || it == "." || it == ".." } ?: "received_file"
}

private val WINDOWS_RESERVED_NAMES = buildSet {
    addAll(listOf("CON", "PRN", "AUX", "NUL"))
    for (index in 1..9) {
        add("COM$index")
        add("LPT$index")
    }
}

internal const val STORAGE_SAFETY_RESERVE_BYTES = 32L * 1024L * 1024L

internal fun canFitIncomingFile(fileSizeBytes: Long, availableBytes: Long): Boolean {
    if (fileSizeBytes < 0 || availableBytes < STORAGE_SAFETY_RESERVE_BYTES) return false
    return fileSizeBytes <= availableBytes - STORAGE_SAFETY_RESERVE_BYTES
}

internal fun encodeTransferFileName(name: String): ByteArray {
    val encodedBuffer = try {
        Charsets.UTF_8.newEncoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .encode(java.nio.CharBuffer.wrap(name))
    } catch (e: java.nio.charset.CharacterCodingException) {
        throw IllegalArgumentException("File name contains invalid Unicode", e)
    }
    val encoded = ByteArray(encodedBuffer.remaining())
    encodedBuffer.get(encoded)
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
