package com.sendro.share

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal fun archiveFolder(context: Context, treeUri: Uri): File {
    val root = DocumentFile.fromTreeUri(context, treeUri)
        ?: throw IOException("تعذّر فتح المجلد")
    val archive = File(context.cacheDir, "SENDRO-folder-${System.currentTimeMillis()}.zip")
    ZipOutputStream(FileOutputStream(archive)).use { zip ->
        fun addDirectory(directory: DocumentFile, prefix: String) {
            for (child in directory.listFiles()) {
                val safeName = child.name.orEmpty()
                    .replace("/", "_").replace("\\", "_")
                    .take(120).ifBlank { "item" }
                val path = if (prefix.isEmpty()) safeName else "$prefix/$safeName"
                if (child.isDirectory) {
                    zip.putNextEntry(ZipEntry("$path/"))
                    zip.closeEntry()
                    addDirectory(child, path)
                } else if (child.isFile) {
                    val input = context.contentResolver.openInputStream(child.uri)
                        ?: throw IOException("تعذّر قراءة $safeName")
                    zip.putNextEntry(ZipEntry(path))
                    input.use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
        }
        addDirectory(root, root.name.orEmpty().replace("/", "_").ifBlank { "folder" })
    }
    return archive
}
