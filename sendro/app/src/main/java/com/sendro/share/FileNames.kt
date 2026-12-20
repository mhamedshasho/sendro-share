package com.sendro.share

import java.io.File

internal fun sanitizeIncomingName(name: String): String {
    val candidate = File(name).name.replace(Regex("[^A-Za-z0-9._ -]"), "_").take(120)
    return candidate.takeUnless { it.isBlank() || it == "." || it == ".." } ?: "received_file"
}
