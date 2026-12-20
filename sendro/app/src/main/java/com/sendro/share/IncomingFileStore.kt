package com.sendro.share

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import java.io.DataInputStream
import java.io.IOException
import java.security.MessageDigest

/**
 * Owns the MediaStore destination and storage preflight independently of an Activity.
 * This allows the receiver to be moved into a service without retaining an Activity.
 */
internal class IncomingFileStore(context: Context) {
    private val appContext = context.applicationContext
    private val resolver = appContext.contentResolver

    fun hasEnoughStorage(size: Long): Boolean {
        if (size < 0) return false
        return try {
            val stats = StatFs(Environment.getExternalStorageDirectory().absolutePath)
            canFitIncomingFile(size, stats.availableBytes)
        } catch (_: Exception) {
            false
        }
    }

    fun save(name: String, size: Long, input: DataInputStream): String {
        if (size < 0) throw IOException("Invalid file size")
        val safeName = sanitizeIncomingName(name)
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, safeName)
            put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream")
            put(MediaStore.Downloads.RELATIVE_PATH, "Download/SENDRO")
            // Keep incomplete transfers invisible to file browsers until verification succeeds.
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("Could not create destination file")

        try {
            writeAndVerify(uri, size, input)
            val published = ContentValues().apply {
                put(MediaStore.Downloads.IS_PENDING, 0)
            }
            if (resolver.update(uri, published, null, null) != 1) {
                throw IOException("Could not publish the received file")
            }
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        return safeName
    }

    private fun writeAndVerify(uri: Uri, size: Long, input: DataInputStream) {
        val expectedDigest = ByteArray(32)
        input.readFully(expectedDigest)
        val digest = MessageDigest.getInstance("SHA-256")
        resolver.openOutputStream(uri)?.use { output ->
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
        } ?: throw IOException("Could not open destination")

        if (!MessageDigest.isEqual(expectedDigest, digest.digest())) {
            throw IOException("File integrity check failed (SHA-256 mismatch)")
        }
    }
}
