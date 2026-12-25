package com.sendro.share

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import java.io.File
import java.util.Locale

/** One selectable row in the SHAREit-style picker. */
internal enum class PickKind { PHOTO, VIDEO, AUDIO, APP, FILE }

internal data class PickItem(
    val key: String,
    val name: String,
    val size: Long,
    val kind: PickKind,
    val uri: Uri? = null,
    val packageName: String? = null,
    val durationMs: Long = 0L,
    val dateAdded: Long = 0L,
    val subtitle: String = ""
)

internal data class PickFolder(val path: String, val name: String, val count: Int, val size: Long, val preview: Uri?)

internal object MediaPermissions {
    fun required(): List<String> {
        if (Build.VERSION.SDK_INT < 33) return listOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        val list = mutableListOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_AUDIO)
        if (Build.VERSION.SDK_INT >= 34) list += "android.permission.READ_MEDIA_VISUAL_USER_SELECTED"
        return list
    }

    private fun granted(context: Context, permission: String): Boolean =
        androidx.core.content.ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    /** Whether the given tab may list its items. Apps and the SAF browser need no permission. */
    fun granted(context: Context, kind: PickKind): Boolean {
        val permission = when (kind) {
            PickKind.PHOTO -> Manifest.permission.READ_MEDIA_IMAGES
            PickKind.VIDEO -> Manifest.permission.READ_MEDIA_VIDEO
            PickKind.AUDIO -> Manifest.permission.READ_MEDIA_AUDIO
            PickKind.APP, PickKind.FILE -> return true
        }
        if (Build.VERSION.SDK_INT < 33) return granted(context, Manifest.permission.READ_EXTERNAL_STORAGE)
        if (granted(context, permission)) return true
        return Build.VERSION.SDK_INT >= 34 && kind != PickKind.AUDIO &&
            granted(context, "android.permission.READ_MEDIA_VISUAL_USER_SELECTED")
    }

    fun hasAny(context: Context): Boolean =
        granted(context, PickKind.PHOTO) || granted(context, PickKind.VIDEO) || granted(context, PickKind.AUDIO)
}

internal object MediaLibrary {
    private const val MAX_ITEMS = 5000

    fun loadMedia(context: Context, kind: PickKind): List<PickItem> {
        val collection = when (kind) {
            PickKind.PHOTO -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            PickKind.VIDEO -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            else -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }
        val projection = when (kind) {
            PickKind.PHOTO -> arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DATE_ADDED)
            PickKind.VIDEO -> arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DATE_ADDED, MediaStore.MediaColumns.DURATION)
            else -> arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DATE_ADDED, MediaStore.MediaColumns.DURATION,
                MediaStore.Audio.Media.ARTIST)
        }
        val selection = if (kind == PickKind.AUDIO) "${MediaStore.Audio.Media.IS_MUSIC} != 0" else null
        val items = mutableListOf<PickItem>()
        try {
            context.contentResolver.query(collection, projection, selection, null,
                "${MediaStore.MediaColumns.DATE_ADDED} DESC")?.use { cursor ->
                val idColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                val nameColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                val sizeColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
                val dateColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_ADDED)
                val durationColumn = cursor.getColumnIndex(MediaStore.MediaColumns.DURATION)
                val artistColumn = cursor.getColumnIndex(MediaStore.Audio.Media.ARTIST)
                while (cursor.moveToNext() && items.size < MAX_ITEMS) {
                    val uri = ContentUris.withAppendedId(collection, cursor.getLong(idColumn))
                    val name = cursor.getString(nameColumn)?.takeIf { it.isNotBlank() } ?: defaultName(kind)
                    items += PickItem(
                        key = uri.toString(),
                        name = name,
                        size = cursor.getLong(sizeColumn).coerceAtLeast(0L),
                        kind = kind,
                        uri = uri,
                        durationMs = if (durationColumn >= 0) cursor.getLong(durationColumn) else 0L,
                        dateAdded = cursor.getLong(dateColumn) * 1000L,
                        subtitle = if (artistColumn >= 0) cursor.getString(artistColumn)?.takeUnless { it == "<unknown>" }.orEmpty() else ""
                    )
                }
            }
        } catch (_: Exception) { }
        return items
    }

    fun loadApps(context: Context): List<PickItem> {
        val manager = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = try { manager.queryIntentActivities(intent, 0) } catch (_: Exception) { emptyList() }
        val seen = HashSet<String>()
        return resolved.mapNotNull { info ->
            val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
            if (pkg == context.packageName || !seen.add(pkg)) return@mapNotNull null
            val app = try { manager.getApplicationInfo(pkg, 0) } catch (_: Exception) { return@mapNotNull null }
            val label = try { app.loadLabel(manager).toString() } catch (_: Exception) { pkg }
            val apk = File(app.sourceDir ?: "")
            if (!apk.isFile) return@mapNotNull null
            PickItem(
                key = "app:$pkg",
                name = label,
                size = apk.length(),
                kind = PickKind.APP,
                packageName = pkg,
                dateAdded = apk.lastModified()
            )
        }.sortedBy { it.name.lowercase(Locale.ROOT) }
    }

    private fun filesUri(): Uri = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)

    private fun loadFileRows(context: Context, selection: String?, args: Array<String>?): List<PickItem> {
        val projection = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DATA,
            MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_ADDED, MediaStore.MediaColumns.MIME_TYPE)
        val items = mutableListOf<PickItem>()
        try {
            context.contentResolver.query(filesUri(), projection, selection, args,
                "${MediaStore.MediaColumns.DATE_ADDED} DESC")?.use { cursor ->
                val idColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                val dataColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATA)
                val nameColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                val sizeColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
                val dateColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_ADDED)
                val mimeColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE)
                while (cursor.moveToNext() && items.size < MAX_ITEMS) {
                    val data = cursor.getString(dataColumn)
                    if (data.isNullOrBlank()) continue
                    val mime = cursor.getString(mimeColumn).orEmpty()
                    val kind = when {
                        mime.startsWith("image/") -> PickKind.PHOTO
                        mime.startsWith("video/") -> PickKind.VIDEO
                        mime.startsWith("audio/") -> PickKind.AUDIO
                        else -> PickKind.FILE
                    }
                    val uri = ContentUris.withAppendedId(filesUri(), cursor.getLong(idColumn))
                    items += PickItem(
                        key = uri.toString(),
                        name = cursor.getString(nameColumn)?.takeIf { it.isNotBlank() } ?: File(data).name,
                        size = cursor.getLong(sizeColumn).coerceAtLeast(0L),
                        kind = kind,
                        uri = uri,
                        dateAdded = cursor.getLong(dateColumn) * 1000L
                    )
                }
            }
        } catch (_: Exception) { }
        return items
    }

    fun loadFolders(context: Context): List<PickFolder> {
        class Aggregate(var count: Int = 0, var size: Long = 0L, var preview: Uri? = null)
        val aggregates = LinkedHashMap<String, Aggregate>()
        val all = loadFileRows(context, "${MediaStore.MediaColumns.SIZE} > 0", null)
        all.forEach { item ->
            val data = item.uri?.let { contentUriToPath(context, it) } ?: return@forEach
            val folder = data.substringBeforeLast('/', "")
            if (folder.isBlank()) return@forEach
            val aggregate = aggregates.getOrPut(folder) { Aggregate() }
            aggregate.count++
            aggregate.size += item.size
            if (aggregate.preview == null && item.kind == PickKind.PHOTO) aggregate.preview = item.uri
        }
        return aggregates.map { (path, aggregate) ->
            PickFolder(path, File(path).name, aggregate.count, aggregate.size, aggregate.preview)
        }.sortedByDescending { it.count }
    }

    fun loadFolderFiles(context: Context, folder: String): List<PickItem> {
        val escaped = folder.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
        return loadFileRows(context,
            "${MediaStore.MediaColumns.DATA} LIKE ? ESCAPE '\\' AND ${MediaStore.MediaColumns.DATA} NOT LIKE ? ESCAPE '\\'",
            arrayOf("$escaped/%", "$escaped/%/%"))
    }

    private fun contentUriToPath(context: Context, uri: Uri): String? = try {
        context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DATA), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    } catch (_: Exception) { null }

    private fun defaultName(kind: PickKind) = when (kind) {
        PickKind.PHOTO -> "photo.jpg"
        PickKind.VIDEO -> "video.mp4"
        PickKind.AUDIO -> "track.mp3"
        else -> "file"
    }
}
