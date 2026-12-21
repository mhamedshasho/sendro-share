package com.sendro.share

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.documentfile.provider.DocumentFile
import java.util.Locale

internal data class LocalDocumentItem(
    val name: String,
    val sizeBytes: Long,
    val mimeType: String?,
    val uri: Uri,
    val modifiedAt: Long
)

internal data class StorageScanResult(
    val files: List<LocalDocumentItem>,
    val duplicateGroups: List<List<LocalDocumentItem>>,
    val largeFiles: List<LocalDocumentItem>,
    val skippedCount: Int
)

internal fun scanUserFolder(context: Context, treeUri: Uri, maxFiles: Int = 5000): StorageScanResult {
    val root = DocumentFile.fromTreeUri(context, treeUri)
        ?: return StorageScanResult(emptyList(), emptyList(), emptyList(), 1)
    val found = mutableListOf<LocalDocumentItem>()
    var skipped = 0
    fun walk(directory: DocumentFile) {
        if (found.size >= maxFiles) return
        val children = try { directory.listFiles() } catch (_: Exception) { skipped++; emptyArray() }
        children.forEach { child ->
            if (found.size >= maxFiles) return@forEach
            try {
                if (child.isDirectory) walk(child)
                else if (child.isFile) {
                    val name = child.name ?: "unnamed"
                    val size = child.length().coerceAtLeast(0L)
                    found += LocalDocumentItem(name, size, child.type, child.uri, child.lastModified())
                }
            } catch (_: Exception) { skipped++ }
        }
    }
    walk(root)
    val duplicateGroups = found.groupBy { it.name.lowercase(Locale.ROOT) to it.sizeBytes }
        .values.filter { it.size > 1 }
    return StorageScanResult(
        files = found.sortedByDescending { it.sizeBytes },
        duplicateGroups = duplicateGroups,
        largeFiles = found.filter { it.sizeBytes >= 100L * 1024L * 1024L }.sortedByDescending { it.sizeBytes },
        skippedCount = skipped + if (found.size >= maxFiles) 1 else 0
    )
}

@Composable
internal fun SendroHomeDashboard(
    profileName: String,
    english: Boolean,
    historyCount: Int,
    onSend: () -> Unit,
    onReceive: () -> Unit,
    onFiles: () -> Unit,
    onDownloads: () -> Unit,
    onMusic: () -> Unit,
    onVideo: () -> Unit,
    onCleaner: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Column(
            Modifier.fillMaxWidth().background(
                MaterialTheme.colorScheme.primary,
                RoundedCornerShape(28.dp)
            ).padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(if (english) "Share directly. No clutter." else "مشاركة مباشرة، بلا حدود", color = Color.White.copy(alpha = .76f), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Text(if (english) "Your files, all in one place." else "كل ملفاتك في مكان واحد.", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.ExtraBold)
            Text(if (english) "Send, receive and explore your content with ease." else "أرسل واستقبل واستكشف محتواك بسهولة من جهازك.", color = Color.White.copy(alpha = .88f), fontSize = 13.sp)
            Text((if (english) "Welcome, " else "مرحباً، ") + profileName, color = Color.White.copy(alpha = .76f), fontSize = 11.sp)
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            PrimaryCircleAction("↑", if (english) "Send" else "إرسال", onSend)
            PrimaryCircleAction("↓", if (english) "Receive" else "استلام", onReceive)
            PrimaryCircleAction("▤", if (english) "Files" else "الملفات", onFiles)
        }

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Text(if (english) "Quick access" else "الوصول السريع", fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
                Text(if (english) "$historyCount transfers" else "$historyCount عملية نقل", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                QuickShortcut("⇩", if (english) "Downloads" else "تنزيل", onDownloads, Modifier.weight(1f))
                QuickShortcut("♫", if (english) "Music" else "الموسيقى", onMusic, Modifier.weight(1f))
                QuickShortcut("▶", if (english) "Video" else "فيديو", onVideo, Modifier.weight(1f))
                QuickShortcut("⌁", if (english) "Cleaner" else "التنظيف", onCleaner, Modifier.weight(1f))
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth().clickable(onClick = onFiles),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("▤", fontSize = 25.sp, color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("سجل الملفات", fontWeight = FontWeight.Bold)
                    Text("راجع عمليات الإرسال والاستلام السابقة", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text("›", fontSize = 24.sp, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@Composable
private fun PrimaryCircleAction(icon: String, title: String, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(
            modifier = Modifier.size(72.dp).clickable(onClick = onClick),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(icon, fontSize = 29.sp, color = MaterialTheme.colorScheme.onPrimaryContainer, fontWeight = FontWeight.Bold)
            }
        }
        Text(title, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun QuickShortcut(icon: String, title: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier.height(86.dp).clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(Modifier.fillMaxSize().padding(7.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text(icon, fontSize = 23.sp, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            Text(title, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

@Composable
internal fun SendroBottomNavigation(
    selected: String,
    onSelect: (String) -> Unit,
    english: Boolean
) {
    Surface(shadowElevation = 12.dp, color = MaterialTheme.colorScheme.surface) {
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 5.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            BottomItem("home", if (english) "Home" else "الرئيسية", "⌂", selected, onSelect, Modifier.weight(1f))
            BottomItem("downloads", if (english) "Downloads" else "تنزيل", "⇩", selected, onSelect, Modifier.weight(1f))
            BottomItem("tools", if (english) "Tools" else "الأدوات", "⌁", selected, onSelect, Modifier.weight(1f))
            BottomItem("account", if (english) "Account" else "حسابي", "◉", selected, onSelect, Modifier.weight(1f))
        }
    }
}

@Composable
private fun BottomItem(
    key: String,
    label: String,
    icon: String,
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier.clickable { onSelect(key) }.padding(vertical = 5.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(icon, fontSize = 19.sp, color = if (selected == key) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        Text(label, fontSize = 9.sp, fontWeight = if (selected == key) FontWeight.Bold else FontWeight.Normal, color = if (selected == key) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun LocalFilesHubScreen(
    mode: String,
    english: Boolean,
    folderLabel: String?,
    result: StorageScanResult?,
    onChooseFolder: () -> Unit,
    onOpenFile: (LocalDocumentItem) -> Unit
) {
    val title = when (mode) {
        "music" -> if (english) "Music" else "الموسيقى"
        "video" -> if (english) "Videos" else "الفيديو"
        "tools" -> if (english) "Storage cleaner" else "تحليل التخزين"
        else -> if (english) "Downloads" else "التنزيلات"
    }
    val files = result?.files.orEmpty().filter {
        when (mode) {
            "music" -> it.mimeType?.startsWith("audio/") == true
            "video" -> it.mimeType?.startsWith("video/") == true
            else -> true
        }
    }
    val duplicates = result?.duplicateGroups.orEmpty().flatten().toSet()
    Column(verticalArrangement = Arrangement.spacedBy(13.dp)) {
        Text(title, fontSize = 23.sp, fontWeight = FontWeight.ExtraBold)
        Card(shape = RoundedCornerShape(20.dp)) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text(folderLabel ?: if (english) "Choose a folder to browse" else "اختر مجلداً لاستعراض محتواه", fontWeight = FontWeight.Bold)
                Text(if (english) "SENDRO uses Android's Storage Access Framework. You choose the folder; the app does not scan private app data." else "يستخدم SENDRO منتقي مجلدات Android. أنت تختار المجلد، ولا يفحص التطبيق بيانات التطبيقات الخاصة.", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Button(onClick = onChooseFolder, modifier = Modifier.fillMaxWidth()) { Text(if (english) "Choose folder" else "اختيار مجلد") }
            }
        }
        if (mode == "tools" && result != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SummaryTile(if (english) "Duplicates" else "مكررات", result.duplicateGroups.size.toString(), Modifier.weight(1f))
                SummaryTile(if (english) "Large files" else "ملفات كبيرة", result.largeFiles.size.toString(), Modifier.weight(1f))
                SummaryTile(if (english) "Scanned" else "تم فحص", result.files.size.toString(), Modifier.weight(1f))
            }
            Text(if (english) "Review candidates manually. Nothing is deleted automatically." else "راجع العناصر المرشحة يدوياً. لا يحذف SENDRO أي ملف تلقائياً.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
        }
        if (result == null) {
            Text(if (english) "No folder selected yet." else "لم يتم اختيار مجلد بعد.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
        } else if (files.isEmpty()) {
            Text(if (english) "No matching files were found in this folder." else "لم يتم العثور على ملفات مطابقة في هذا المجلد.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
        } else {
            Text(if (english) "${files.size} files" else "${files.size} ملف", fontWeight = FontWeight.Bold)
            files.take(300).forEach { file ->
                Card(
                    modifier = Modifier.fillMaxWidth().clickable { onOpenFile(file) },
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (file.mimeType?.startsWith("image/") == true) "▧" else if (file.mimeType?.startsWith("video/") == true) "▶" else if (file.mimeType?.startsWith("audio/") == true) "♫" else "▤", fontSize = 22.sp, color = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(file.name, fontWeight = FontWeight.SemiBold, maxLines = 1, fontSize = 12.sp)
                            Text(android.text.format.Formatter.formatFileSize(LocalContext.current, file.sizeBytes), fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (duplicates.contains(file)) Text(if (english) "Duplicate?" else "مكرر؟", color = Color(0xFFB7791F), fontSize = 9.sp)
                        if (mode == "tools" && file.sizeBytes >= 100L * 1024L * 1024L) Text(if (english) "Large" else "كبير", color = Color(0xFFB7791F), fontSize = 9.sp)
                    }
                }
            }
            if (result.skippedCount > 0) Text(if (english) "Some items could not be read or the scan limit was reached." else "تعذرت قراءة بعض العناصر أو تم الوصول إلى حد الفحص.", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SummaryTile(title: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier, shape = RoundedCornerShape(15.dp)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(value, fontSize = 21.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.primary)
            Text(title, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
