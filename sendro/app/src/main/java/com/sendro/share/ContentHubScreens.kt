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
    val primary = MaterialTheme.colorScheme.primary
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Column(
            Modifier.fillMaxWidth()
                .background(primary, RoundedCornerShape(28.dp))
                .padding(horizontal = 22.dp, vertical = 23.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(color = Color.White.copy(alpha = .16f), shape = RoundedCornerShape(50)) {
                Text(
                    if (english) "YOUR NEARBY SHARING SPACE" else "مساحتك للمشاركة القريبة",
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp,
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp)
                )
            }
            Text(
                if (english) "Move files.\nKeep it simple." else "انقل ملفاتك،\nبكل بساطة.",
                color = Color.White,
                fontSize = 29.sp,
                lineHeight = 34.sp,
                fontWeight = FontWeight.ExtraBold
            )
            Text(
                if (english) "Welcome, $profileName · Direct sharing over your local network" else "أهلاً $profileName · مشاركة مباشرة عبر الشبكة المحلية",
                color = Color.White.copy(alpha = .86f),
                fontSize = 12.sp
            )
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TransferActionCard(
                title = if (english) "Send" else "إرسال",
                subtitle = if (english) "Choose files and a device" else "اختر الملفات والجهاز",
                symbol = "↑",
                primary = primary,
                modifier = Modifier.weight(1f),
                onClick = onSend
            )
            TransferActionCard(
                title = if (english) "Receive" else "استقبال",
                subtitle = if (english) "Show your pairing code" else "اعرض رمز الاقتران",
                symbol = "↓",
                primary = primary,
                modifier = Modifier.weight(1f),
                onClick = onReceive
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Text(if (english) "Explore" else "استكشف", fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
                TextButton(onClick = onFiles, contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text(if (english) "$historyCount transfers" else "$historyCount عملية نقل", color = primary, fontSize = 11.sp)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                QuickShortcut("⇩", if (english) "Downloads" else "تنزيلات", onDownloads, Modifier.weight(1f))
                QuickShortcut("♫", if (english) "Music" else "موسيقى", onMusic, Modifier.weight(1f))
                QuickShortcut("▶", if (english) "Video" else "فيديو", onVideo, Modifier.weight(1f))
                QuickShortcut("⌁", if (english) "Tools" else "أدوات", onCleaner, Modifier.weight(1f))
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth().clickable(onClick = onFiles),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = RoundedCornerShape(13.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                    Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                        Text("▤", fontSize = 23.sp, color = primary, fontWeight = FontWeight.Bold)
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(if (english) "Transfer history" else "سجل النقل", fontWeight = FontWeight.Bold)
                    Text(if (english) "Review your recent sends and receives" else "راجع عمليات الإرسال والاستقبال الأخيرة", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text("›", fontSize = 24.sp, color = primary)
            }
        }
    }
}

@Composable
private fun TransferActionCard(
    title: String,
    subtitle: String,
    symbol: String,
    primary: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Card(
        modifier = modifier.heightIn(min = 150.dp).clickable(onClick = onClick),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
                Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    Text(symbol, fontSize = 29.sp, color = primary, fontWeight = FontWeight.ExtraBold)
                }
            }
            Text(title, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onSurface)
            Text(subtitle, fontSize = 10.sp, lineHeight = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun QuickShortcut(icon: String, title: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier.heightIn(min = 82.dp).clickable(onClick = onClick),
        shape = RoundedCornerShape(17.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(Modifier.fillMaxSize().padding(horizontal = 5.dp, vertical = 9.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text(icon, fontSize = 22.sp, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            Text(title, fontSize = 9.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, color = MaterialTheme.colorScheme.onSurface)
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
            BottomItem("downloads", if (english) "Downloads" else "تنزيلات", "⇩", selected, onSelect, Modifier.weight(1f))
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
    Column(
        modifier.clickable { onSelect(key) }.padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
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
