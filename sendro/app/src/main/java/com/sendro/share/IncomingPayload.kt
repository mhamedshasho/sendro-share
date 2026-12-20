package com.sendro.share

import java.io.DataInputStream
import java.io.IOException
import java.io.OutputStream
import java.security.MessageDigest

/** Copies exactly the declared payload length and verifies its SHA-256 digest. */
internal fun copyAndVerifyIncomingPayload(
    input: DataInputStream,
    output: OutputStream,
    size: Long,
    expectedDigest: ByteArray
) {
    if (size < 0) throw IOException("Invalid file size")
    if (expectedDigest.size != 32) throw IOException("Invalid SHA-256 digest length")

    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(64 * 1024)
    var remaining = size
    while (remaining > 0) {
        val count = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
        if (count < 0) throw IOException("Transfer ended unexpectedly")
        digest.update(buffer, 0, count)
        output.write(buffer, 0, count)
        remaining -= count
    }
    output.flush()

    if (!MessageDigest.isEqual(expectedDigest, digest.digest())) {
        throw IOException("File integrity check failed (SHA-256 mismatch)")
    }
}
