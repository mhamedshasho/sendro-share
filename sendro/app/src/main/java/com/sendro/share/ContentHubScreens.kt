package com.sendro.share

import android.content.Context
import android.net.Uri
import android.webkit.SafeBrowsingResponse
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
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
    onCleaner: () -> Unit,
    onGames: () -> Unit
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

        HomeGamePreview(english, onGames)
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
private fun HomeGamePreview(english: Boolean, onGames: () -> Unit) {
    var selectedTab by remember { mutableStateOf(0) }
    val allGames = listOf(
        Triple(if (english) "Number dash" else "تحدي الأرقام", "trending", "01"),
        Triple(if (english) "Quick memory" else "ذاكرة سريعة", "offline", "02"),
        Triple(if (english) "Smart puzzles" else "ألغاز ذكية", "trending", "03"),
        Triple(if (english) "Color order" else "ترتيب الألوان", "offline", "04"),
        Triple(if (english) "Focus test" else "اختبار التركيز", "trending", "05"),
        Triple(if (english) "Word play" else "لعبة الكلمات", "mine", "06")
    )
    val visibleGames = when (selectedTab) {
        1 -> allGames.filter { it.second == "offline" }
        2 -> allGames.filter { it.second == "mine" }
        else -> allGames.filter { it.second == "trending" }
    }
    Column(verticalArrangement = Arrangement.spacedBy(11.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text(if (english) "Games center" else "مركز الألعاب", fontSize = 17.sp, fontWeight = FontWeight.ExtraBold)
            TextButton(onClick = onGames) { Text(if (english) "See all" else "عرض الكل") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            listOf(if (english) "Trending" else "رائج", if (english) "Offline" else "بدون إنترنت", if (english) "My games" else "ألعابي").forEachIndexed { index, label ->
                Surface(
                    modifier = Modifier.clickable { selectedTab = index },
                    shape = RoundedCornerShape(50),
                    color = if (selectedTab == index) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Text(label, modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp), color = if (selectedTab == index) Color.White else MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            visibleGames.take(3).forEachIndexed { index, game ->
                val colors = listOf(Color(0xFF315C74), Color(0xFF76548D), Color(0xFF9A5A43))
                Box(
                    Modifier.weight(1f).aspectRatio(1f).background(colors[index], RoundedCornerShape(17.dp)).clickable(onClick = onGames).padding(10.dp),
                    contentAlignment = Alignment.BottomStart
                ) {
                    Text(game.first, color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
                }
            }
        }
        Text(if (english) "Original demo artwork. Add an HTTPS HTML5 game URL in the Games page." else "ألعاب تجريبية بواجهات أصلية. يمكن إضافة روابط ألعاب HTML5 من صفحة الألعاب.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.sp)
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
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Surface(
                        modifier = Modifier.offset(y = (-7).dp).size(48.dp).clickable { onSelect("games") },
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary,
                        shadowElevation = 7.dp
                    ) {
                        Box(contentAlignment = Alignment.Center) { Text("♟", color = Color.White, fontSize = 22.sp) }
                    }
                    Text(if (english) "Games" else "ألعاب", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                }
            }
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
internal fun GamesHubScreen(
    english: Boolean,
    onOpenUrl: (String) -> Unit
) {
    val games = listOf(
        (if (english) "Number dash" else "تحدي الأرقام") to "offline",
        (if (english) "Quick memory" else "ذاكرة سريعة") to "offline",
        (if (english) "Smart puzzles" else "ألغاز ذكية") to "trending",
        (if (english) "Color order" else "ترتيب الألوان") to "offline",
        (if (english) "Focus test" else "اختبار التركيز") to "trending",
        (if (english) "Word play" else "لعبة الكلمات") to "trending"
    )
    val context = LocalContext.current
    val gamePrefs = remember { context.getSharedPreferences("sendro_games", Context.MODE_PRIVATE) }
    val saved = remember { mutableStateListOf<String>().apply { addAll(gamePrefs.getStringSet("saved_names", emptySet()).orEmpty()) } }
    val savedUrls = remember {
        saved.associateWith { name -> gamePrefs.getString("url_$name", null).orEmpty() }.toMutableMap()
    }
    var selectedGame by remember { mutableStateOf<String?>(null) }
    var selectedGameUrl by remember { mutableStateOf("") }
    var tab by remember { mutableStateOf("trending") }
    var showAdd by remember { mutableStateOf(false) }
    var gameName by remember { mutableStateOf("") }
    var gameUrl by remember { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(if (english) "Games center" else "مركز الألعاب", fontSize = 23.sp, fontWeight = FontWeight.ExtraBold)
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            listOf("trending" to if (english) "Trending" else "رائج", "offline" to if (english) "Offline" else "بدون إنترنت", "mine" to if (english) "My games" else "ألعابي").forEach { (key, label) ->
                FilterChip(selected = tab == key, onClick = { tab = key }, label = { Text(label, fontSize = 11.sp) })
            }
        }
        val visible = when (tab) {
            "offline" -> games.filter { it.second == "offline" }
            "mine" -> saved.toList().map { it to "saved" }
            else -> games.filter { it.second == "trending" }
        }
        if (visible.isEmpty()) {
            Card(shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text(if (english) "Your list is empty" else "قائمتك فارغة", fontWeight = FontWeight.Bold)
                    Text(if (english) "Save a game or add an HTML5 game URL." else "احفظ لعبة من القائمة أو أضف رابط لعبة HTML5.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        } else {
            visible.chunked(3).forEachIndexed { rowIndex, row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    row.forEachIndexed { columnIndex, item ->
                        val palette = listOf(Color(0xFF315C74), Color(0xFF76548D), Color(0xFF9A5A43), Color(0xFF52745B), Color(0xFF6D658D), Color(0xFF8A6A39))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Box(
                                Modifier.fillMaxWidth().aspectRatio(1f).background(palette[(rowIndex * 3 + columnIndex) % palette.size], RoundedCornerShape(17.dp)).clickable {
                                    val savedUrl = savedUrls[item.first]
                                    if (!savedUrl.isNullOrBlank()) onOpenUrl(savedUrl)
                                    else { selectedGame = item.first; selectedGameUrl = "" }
                                }.padding(9.dp),
                                contentAlignment = Alignment.BottomStart
                            ) {
                                Text(item.first, color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TextButton(onClick = {
                                    if (saved.contains(item.first)) {
                                        saved.remove(item.first)
                                        savedUrls.remove(item.first)
                                        gamePrefs.edit().putStringSet("saved_names", saved.toSet()).remove("url_${item.first}").apply()
                                    } else {
                                        saved.add(item.first)
                                        gamePrefs.edit().putStringSet("saved_names", saved.toSet()).apply()
                                    }
                                }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(0.dp)) {
                                    Text(if (saved.contains(item.first)) "★" else "☆", fontSize = 19.sp)
                                }
                                Text(item.first, fontSize = 9.sp, maxLines = 1, modifier = Modifier.weight(3f))
                            }
                        }
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        OutlinedButton(onClick = { showAdd = true }, modifier = Modifier.fillMaxWidth()) {
            Text(if (english) "Add your HTML5 game URL" else "إضافة رابط لعبة HTML5")
        }
        Text(if (english) "Catalog artwork is original placeholder artwork. Only HTTPS URLs you provide can be opened; no third-party game assets are bundled." else "رسومات الكتالوج أصلية وتجريبية. يمكن فتح روابط HTTPS التي تضيفها فقط؛ لا توجد أصول ألعاب محمية بحقوق نشر مضمّنة.", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    selectedGame?.let { name ->
        AlertDialog(
            onDismissRequest = { selectedGame = null },
            title = { Text(if (english) "Connect game URL" else "إضافة رابط للعبة: $name") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (english) "This catalog entry is artwork only. Add an HTTPS HTML5 game URL to make it playable." else "هذه بطاقة كتالوج تجريبية. أضف رابط HTTPS للعبة HTML5 لتصبح قابلة للتشغيل.", fontSize = 12.sp)
                    OutlinedTextField(value = selectedGameUrl, onValueChange = { selectedGameUrl = it.take(500) }, label = { Text("HTTPS URL") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), singleLine = true)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val url = selectedGameUrl.trim()
                    if (url.startsWith("https://") && url.length < 500) {
                        if (!saved.contains(name)) saved.add(name)
                        savedUrls[name] = url
                        gamePrefs.edit().putStringSet("saved_names", saved.toSet()).putString("url_$name", url).apply()
                        selectedGame = null
                        onOpenUrl(url)
                    }
                }) { Text(if (english) "Save & play" else "حفظ وتشغيل") }
            },
            dismissButton = { TextButton(onClick = { selectedGame = null }) { Text(if (english) "Cancel" else "إلغاء") } }
        )
    }
    if (showAdd) {
        AlertDialog(
            onDismissRequest = { showAdd = false },
            title = { Text(if (english) "Add a game" else "إضافة لعبة") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    OutlinedTextField(value = gameName, onValueChange = { gameName = it.take(50) }, label = { Text(if (english) "Game name" else "اسم اللعبة") }, singleLine = true)
                    OutlinedTextField(value = gameUrl, onValueChange = { gameUrl = it.take(500) }, label = { Text("HTTPS URL") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), singleLine = true)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val normalized = gameUrl.trim()
                    if (gameName.isNotBlank() && normalized.startsWith("https://") && normalized.length < 500) {
                        if (!saved.contains(gameName.trim())) saved.add(gameName.trim())
                        savedUrls[gameName.trim()] = normalized
                        gamePrefs.edit().putStringSet("saved_names", saved.toSet()).putString("url_${gameName.trim()}", normalized).apply()
                        onOpenUrl(normalized)
                        showAdd = false
                        gameName = ""
                        gameUrl = ""
                    }
                }) { Text(if (english) "Save & open" else "حفظ وفتح") }
            },
            dismissButton = { TextButton(onClick = { showAdd = false }) { Text(if (english) "Cancel" else "إلغاء") } }
        )
    }
}

@Composable
internal fun GameWebViewDialog(url: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("HTML5 game") },
        text = {
            AndroidView(
                modifier = Modifier.fillMaxWidth().height(480.dp),
                factory = {
                    WebView(context).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        if (android.os.Build.VERSION.SDK_INT >= 26) settings.safeBrowsingEnabled = true
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                return request.url.scheme != "https"
                            }
                        }
                        loadUrl(url)
                    }
                },
                update = { }
            )
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("إغلاق") } }
    )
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
