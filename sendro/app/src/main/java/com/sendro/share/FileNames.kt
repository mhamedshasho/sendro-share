package com.sendro.share

import java.io.File

internal fun sanitizeIncomingName(name: String): String {
    val candidate = File(name).name.replace(Regex("[^A-Za-z0-9._ -]"), "_").take(120)
    return candidate.takeUnless { it.isBlank() || it == "." || it == ".." } ?: "received_file"
}

internal const val STORAGE_SAFETY_RESERVE_BYTES = 32L * 1024L * 1024L

internal fun canFitIncomingFile(fileSizeBytes: Long, availableBytes: Long): Boolean {
    if (fileSizeBytes < 0 || availableBytes < STORAGE_SAFETY_RESERVE_BYTES) return false
    return fileSizeBytes <= availableBytes - STORAGE_SAFETY_RESERVE_BYTES
}
