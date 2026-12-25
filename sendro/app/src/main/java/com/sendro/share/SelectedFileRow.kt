package com.sendro.share

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.media.MediaMetadataRetriever
import android.media.ThumbnailUtils
import android.os.CancellationSignal
import android.util.Size
import android.content.pm.PackageManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private data class FilePreviewData(
    val bitmap: Bitmap?,
    val category: String,
    val detail: String
)

@Composable
internal fun SelectedFileRow(
    file: File,
    enabled: Boolean,
    english: Boolean = false,
    onRemove: () -> Unit
) {
    val context = LocalContext.current
    var preview by remember(file.absolutePath, file.lastModified()) { mutableStateOf<FilePreviewData?>(null) }
    LaunchedEffect(context, file.absolutePath, file.lastModified()) {
        preview = withContext(Dispatchers.IO) { loadFilePreview(context, file) }
    }
    val data = preview
    Row(
        modifier = Modifier.fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.48f), RoundedCornerShape(16.dp))
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp)
    ) {
        if (data?.bitmap != null) {
            Image(
                bitmap = data.bitmap.asImageBitmap(),
                contentDescription = "معاينة ${file.name}",
                modifier = Modifier.size(58.dp).background(MaterialTheme.colorScheme.surface, RoundedCornerShape(12.dp)),
            )
        } else {
            Surface(
                modifier = Modifier.size(58.dp),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primaryContainer
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(fileCategoryIcon(data?.category ?: categoryFor(file)), fontSize = 25.sp)
                }
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(file.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 2)
            Text(
                listOfNotNull(
                    data?.category ?: categoryFor(file),
                    file.extension.takeIf { it.isNotBlank() }?.uppercase()?.let { ".$it" },
                    android.text.format.Formatter.formatFileSize(context, file.length()),
                    data?.detail?.takeIf { it.isNotBlank() }
                ).joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2
            )
            Text(if (english) "Ready to send" else "جاهز للإرسال", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        }
        TextButton(enabled = enabled, onClick = onRemove) { Text(if (english) "Remove" else "إزالة") }
    }
}

private fun categoryFor(file: File): String = when (file.extension.lowercase()) {
    "jpg", "jpeg", "png", "webp", "gif", "bmp", "heic" -> "صورة"
    "mp4", "mkv", "mov", "webm", "3gp", "avi" -> "فيديو"
    "mp3", "wav", "m4a", "ogg", "flac", "aac" -> "صوت"
    "apk", "aab" -> "تطبيق Android"
    "zip", "rar", "7z", "tar", "gz" -> "أرشيف"
    "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt" -> "مستند"
    else -> "ملف"
}

private fun fileCategoryIcon(category: String): String = when (category) {
    "صورة" -> "▧"
    "فيديو" -> "▶"
    "صوت" -> "♫"
    "تطبيق Android" -> "▣"
    "أرشيف" -> "▤"
    "مستند" -> "▧"
    else -> "◫"
}

private fun loadFilePreview(context: Context, file: File): FilePreviewData {
    if (!file.isFile || !file.canRead()) return FilePreviewData(null, categoryFor(file), "تعذرت قراءة الملف")
    val ext = file.extension.lowercase()
    return try {
        when (categoryFor(file)) {
            "صورة" -> {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.absolutePath, bounds)
                val sample = calculateSampleSize(bounds.outWidth, bounds.outHeight, 256, 256)
                val bitmap = BitmapFactory.decodeFile(
                    file.absolutePath,
                    BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.RGB_565 }
                )
                FilePreviewData(bitmap, "صورة", "معاينة مصغرة")
            }
            "فيديو" -> {
                val bitmap = if (android.os.Build.VERSION.SDK_INT >= 29) {
                    ThumbnailUtils.createVideoThumbnail(file, Size(256, 256), CancellationSignal())
                } else null
                val retriever = MediaMetadataRetriever()
                val duration = try {
                    retriever.setDataSource(file.absolutePath)
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                } finally { retriever.release() }
                FilePreviewData(bitmap, "فيديو", duration?.let(::formatDuration) ?: "مدة غير متاحة")
            }
            "صوت" -> {
                val retriever = MediaMetadataRetriever()
                val duration = try {
                    retriever.setDataSource(file.absolutePath)
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                } finally { retriever.release() }
                FilePreviewData(null, "صوت", duration?.let(::formatDuration) ?: "مدة غير متاحة")
            }
            "تطبيق Android" -> {
                val info = if (android.os.Build.VERSION.SDK_INT >= 33) {
                    context.packageManager.getPackageArchiveInfo(file.absolutePath, PackageManager.PackageInfoFlags.of(0))
                } else {
                    @Suppress("DEPRECATION")
                    context.packageManager.getPackageArchiveInfo(file.absolutePath, 0)
                }
                val appInfo = info?.applicationInfo
                if (appInfo != null) {
                    appInfo.sourceDir = file.absolutePath
                    appInfo.publicSourceDir = file.absolutePath
                    val icon = appInfo.loadIcon(context.packageManager)
                    FilePreviewData(drawableToBitmap(icon), "تطبيق Android", "${appInfo.loadLabel(context.packageManager)} · ${info.packageName}")
                } else FilePreviewData(null, "تطبيق Android", "حزمة APK غير قابلة للقراءة")
            }
            else -> FilePreviewData(null, categoryFor(file), when (ext) {
                "pdf" -> "مستند PDF"
                "zip", "rar", "7z" -> "ملف مضغوط"
                else -> "امتداد .$ext"
            })
        }
    } catch (_: Exception) {
        FilePreviewData(null, categoryFor(file), "المعاينة غير متاحة")
    }
}

private fun calculateSampleSize(width: Int, height: Int, targetWidth: Int, targetHeight: Int): Int {
    var sample = 1
    if (width > targetWidth || height > targetHeight) {
        var halfWidth = width / 2
        var halfHeight = height / 2
        while (halfWidth / sample >= targetWidth && halfHeight / sample >= targetHeight) sample *= 2
    }
    return sample.coerceAtLeast(1)
}

private fun formatDuration(durationMs: Long): String {
    val seconds = (durationMs / 1000).coerceAtLeast(0)
    return "%d:%02d".format(seconds / 60, seconds % 60)
}

private fun drawableToBitmap(drawable: Drawable): Bitmap? {
    val width = drawable.intrinsicWidth.coerceIn(1, 256)
    val height = drawable.intrinsicHeight.coerceIn(1, 256)
    return try {
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { bitmap ->
            val canvas = Canvas(bitmap)
            drawable.setBounds(0, 0, width, height)
            drawable.draw(canvas)
        }
    } catch (_: Exception) { null }
}
