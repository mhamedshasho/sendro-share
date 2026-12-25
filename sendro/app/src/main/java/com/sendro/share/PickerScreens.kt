package com.sendro.share

import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.core.graphics.drawable.toBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

// ---------------------------------------------------------------------------- picker

internal enum class PickTab { MUSIC, PHOTOS, APPS, VIDEOS, FILES }

private fun tabLabel(tab: PickTab, english: Boolean): String = when (tab) {
    PickTab.MUSIC -> if (english) "Music" else "الموسيقى"
    PickTab.PHOTOS -> if (english) "Photos" else "صور"
    PickTab.APPS -> if (english) "Apps" else "التطبيقات"
    PickTab.VIDEOS -> if (english) "Videos" else "فيديوهات"
    PickTab.FILES -> if (english) "Files" else "الملفات"
}

private fun tabKind(tab: PickTab): PickKind = when (tab) {
    PickTab.MUSIC -> PickKind.AUDIO
    PickTab.PHOTOS -> PickKind.PHOTO
    PickTab.APPS -> PickKind.APP
    PickTab.VIDEOS -> PickKind.VIDEO
    PickTab.FILES -> PickKind.FILE
}

@Composable
internal fun PickerScreen(
    english: Boolean,
    addMode: Boolean,
    selection: List<PickItem>,
    extraFiles: List<File>,
    busy: Boolean,
    permissionMissing: Boolean,
    permissionRevision: Int,
    status: String,
    onGrantPermission: () -> Unit,
    onToggle: (PickItem) -> Unit,
    onClear: () -> Unit,
    onRemoveExtra: (Int) -> Unit,
    onBrowseAll: () -> Unit,
    onBrowseFolder: () -> Unit,
    onBack: () -> Unit,
    onNext: () -> Unit
) {
    val context = LocalContext.current
    var tab by rememberSaveable { mutableStateOf(PickTab.PHOTOS) }
    var gridMode by rememberSaveable { mutableStateOf(true) }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var folder by remember { mutableStateOf<PickFolder?>(null) }
    var loading by remember { mutableStateOf(true) }
    var items by remember { mutableStateOf<List<PickItem>>(emptyList()) }
    var folders by remember { mutableStateOf<List<PickFolder>>(emptyList()) }
    var showSelection by remember { mutableStateOf(false) }
    var permissionGranted by remember { mutableStateOf(MediaPermissions.granted(context, tabKind(tab))) }
    val selectedKeys = remember(selection) { selection.mapTo(HashSet()) { it.key } }

    LaunchedEffect(tab, folder, permissionRevision, permissionMissing) {
        permissionGranted = MediaPermissions.granted(context, tabKind(tab))
        if (!permissionGranted) { items = emptyList(); loading = false; return@LaunchedEffect }
        loading = true
        val appContext = context.applicationContext
        if (tab == PickTab.FILES && folder == null) {
            folders = withContext(Dispatchers.IO) { MediaLibrary.loadFolders(appContext) }
            items = emptyList()
        } else {
            items = withContext(Dispatchers.IO) {
                when (tab) {
                    PickTab.FILES -> folder?.let { MediaLibrary.loadFolderFiles(appContext, it.path) } ?: emptyList()
                    PickTab.APPS -> MediaLibrary.loadApps(appContext)
                    else -> MediaLibrary.loadMedia(appContext, tabKind(tab))
                }
            }
        }
        loading = false
    }

    val trimmedQuery = query.trim()
    val visible = remember(items, trimmedQuery) {
        if (trimmedQuery.isEmpty()) items
        else items.filter { it.name.contains(trimmedQuery, ignoreCase = true) || it.subtitle.contains(trimmedQuery, ignoreCase = true) }
    }
    val totalCount = selection.size + extraFiles.size
    val totalSize = selection.sumOf { it.size } + extraFiles.sumOf { it.length() }

    Column(Modifier.fillMaxSize()) {
        PickerTopBar(
            title = when {
                addMode -> if (english) "Add files" else "إضافة ملفات"
                else -> if (english) "Select files" else "حدد الملفات"
            },
            placeholder = if (english) "Search" else "بحث",
            searching = searchOpen,
            query = query,
            onQuery = { query = it },
            onSearchToggle = { searchOpen = !searchOpen; if (!searchOpen) query = "" },
            onBack = onBack
        )
        PickerTabs(tab, english) { newTab ->
            if (newTab != tab) { tab = newTab; folder = null; query = ""; searchOpen = false }
        }

        if (status.isNotBlank()) {
            Text(status, fontSize = 12.sp, color = Palette.textSecondary,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            val showFolderList = tab == PickTab.FILES && folder == null
            when {
                showFolderList -> FolderList(
                    folders = folders,
                    loading = loading,
                    english = english,
                    onOpenFolder = { folder = it },
                    onBrowseAll = onBrowseAll,
                    onBrowseFolder = onBrowseFolder
                )
                !permissionGranted -> PermissionCard(english, onGrantPermission)
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Palette.primary, strokeWidth = 3.dp, modifier = Modifier.size(32.dp))
                }
                visible.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    EmptyHint(
                        "◫",
                        when {
                            trimmedQuery.isNotEmpty() -> if (english) "No matches" else "لا توجد نتائج"
                            tab == PickTab.APPS -> if (english) "No apps found" else "لا توجد تطبيقات"
                            else -> if (english) "Nothing here yet" else "لا يوجد شيء هنا"
                        }
                    )
                }
                else -> Column(Modifier.fillMaxSize()) {
                    if (tab == PickTab.FILES && folder != null) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = { folder = null }) {
                                Text(if (english) "‹ Folders" else "المجلدات ›", color = Palette.primary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            }
                            Text(folder?.name.orEmpty(), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Palette.text,
                                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Text(if (english) "${visible.size} item(s)" else "${visible.size} عنصر", fontSize = 11.sp, color = Palette.textSecondary)
                        }
                    }
                    if (gridMode) {
                        ItemGrid(visible, selectedKeys, english, tab == PickTab.APPS) { onToggle(it) }
                    } else {
                        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 12.dp)) {
                            items(visible, key = { it.key }) { item ->
                                ListCell(item, item.key in selectedKeys, english) { onToggle(item) }
                            }
                        }
                    }
                }
            }
        }

        PickerBottomBar(
            english = english,
            gridMode = gridMode,
            count = totalCount,
            size = totalSize,
            busy = busy,
            onGridChange = { gridMode = it },
            onShowSelection = { showSelection = true },
            onNext = onNext
        )
    }

    if (showSelection) {
        SelectionSheet(
            english = english,
            selection = selection,
            extraFiles = extraFiles,
            busy = busy,
            onRemove = onToggle,
            onRemoveExtra = onRemoveExtra,
            onClear = onClear,
            onDismiss = { showSelection = false }
        )
    }
}

// ---------------------------------------------------------------------------- top bar + tabs

@Composable
private fun PickerTopBar(
    title: String,
    placeholder: String,
    searching: Boolean,
    query: String,
    onQuery: (String) -> Unit,
    onSearchToggle: () -> Unit,
    onBack: () -> Unit
) {
    Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onBack), contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, tint = Palette.text, modifier = Modifier.size(22.dp))
        }
        if (searching) {
            BasicTextField(
                value = query,
                onValueChange = onQuery,
                singleLine = true,
                textStyle = TextStyle(fontSize = 15.sp, color = Palette.text),
                cursorBrush = SolidColor(Palette.primary),
                modifier = Modifier.weight(1f).padding(horizontal = 6.dp),
                decorationBox = { inner ->
                    Surface(shape = RoundedCornerShape(18.dp), color = Palette.divider.copy(alpha = 0.6f), modifier = Modifier.height(38.dp).fillMaxWidth()) {
                        Box(Modifier.padding(horizontal = 14.dp), contentAlignment = Alignment.CenterStart) {
                            if (query.isEmpty()) Text(placeholder, color = Palette.textSecondary, fontSize = 14.sp)
                            inner()
                        }
                    }
                }
            )
        } else {
            Text(title, fontSize = 19.sp, fontWeight = FontWeight.Bold, color = Palette.text,
                modifier = Modifier.weight(1f).padding(horizontal = 4.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onSearchToggle), contentAlignment = Alignment.Center) {
            Icon(if (searching) Icons.Filled.Close else Icons.Filled.Search, contentDescription = null, tint = Palette.text, modifier = Modifier.size(22.dp))
        }
    }
}

@Composable
private fun PickerTabs(tab: PickTab, english: Boolean, onSelect: (PickTab) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp)) {
            PickTab.entries.forEach { entry ->
                val selected = entry == tab
                Column(
                    Modifier.clickable { onSelect(entry) }.padding(horizontal = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        tabLabel(entry, english),
                        fontSize = 15.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        color = if (selected) Palette.primary else Palette.textSecondary,
                        modifier = Modifier.padding(top = 10.dp, bottom = 8.dp)
                    )
                    Box(Modifier.height(3.dp).width(40.dp).clip(RoundedCornerShape(2.dp))
                        .background(if (selected) Palette.primary else Color.Transparent))
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Palette.divider))
    }
}

// ---------------------------------------------------------------------------- content

@Composable
private fun ItemGrid(items: List<PickItem>, selectedKeys: Set<String>, english: Boolean, sortAsApps: Boolean, onToggle: (PickItem) -> Unit) {
    val groups = remember(items, sortAsApps, english) {
        if (sortAsApps) listOf("" to items) else groupByDay(items, english)
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 6.dp, end = 6.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        groups.forEach { (label, list) ->
            if (label.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Palette.textSecondary,
                        modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 2.dp))
                }
            }
            items(list, key = { it.key }) { item ->
                GridCell(item, item.key in selectedKeys, english) { onToggle(item) }
            }
        }
    }
}

@Composable
private fun GridCell(item: PickItem, selected: Boolean, english: Boolean, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).pointerInput(Unit) { detectTapGestures { onClick() } }.padding(2.dp)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(6.dp))
                .background(if (Palette.dark) Color(0xFF26292C) else Palette.divider.copy(alpha = 0.55f))
        ) {
            PickThumb(item, Modifier.fillMaxSize(), english)
            if (item.kind == PickKind.VIDEO && item.durationMs > 0) {
                Text(pickDuration(item.durationMs), color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp))
            }
            PickCheck(selected, Modifier.align(Alignment.TopStart).padding(5.dp))
        }
        Text(
            item.name,
            fontSize = 10.sp,
            color = if (selected) Palette.primary else Palette.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Start,
            modifier = Modifier.padding(horizontal = 2.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun ListCell(item: PickItem, selected: Boolean, english: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(48.dp).clip(RoundedCornerShape(8.dp))
            .background(if (Palette.dark) Color(0xFF26292C) else Palette.divider.copy(alpha = 0.55f))) {
            PickThumb(item, Modifier.fillMaxSize(), english)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(item.name, fontSize = 14.sp, color = if (selected) Palette.primary else Palette.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(itemSubtitle(item, english), fontSize = 11.sp, color = Palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        PickCheck(selected)
    }
}

private fun itemSubtitle(item: PickItem, english: Boolean): String {
    val parts = mutableListOf<String>()
    if (item.size > 0) parts += humanSize(item.size)
    when (item.kind) {
        PickKind.VIDEO, PickKind.AUDIO -> pickDuration(item.durationMs).takeIf { it.isNotEmpty() }?.let { parts += it }
        else -> Unit
    }
    if (item.kind == PickKind.AUDIO && item.subtitle.isNotBlank()) parts += item.subtitle
    if (item.dateAdded > 0 && item.kind != PickKind.APP) parts += SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(Date(item.dateAdded))
    return parts.joinToString(" · ")
}

private fun groupByDay(items: List<PickItem>, english: Boolean): List<Pair<String, List<PickItem>>> {
    if (items.isEmpty()) return emptyList()
    val calendar = Calendar.getInstance()
    calendar.set(Calendar.HOUR_OF_DAY, 0); calendar.set(Calendar.MINUTE, 0); calendar.set(Calendar.SECOND, 0); calendar.set(Calendar.MILLISECOND, 0)
    val todayStart = calendar.timeInMillis
    val yesterdayStart = todayStart - 24L * 3600L * 1000L
    val formatter = SimpleDateFormat("d MMMM yyyy", Locale.getDefault())
    val grouped = LinkedHashMap<String, MutableList<PickItem>>()
    items.forEach { item ->
        val label = when {
            item.dateAdded >= todayStart -> if (english) "Today" else "اليوم"
            item.dateAdded >= yesterdayStart -> if (english) "Yesterday" else "أمس"
            item.dateAdded > 0 -> formatter.format(Date(item.dateAdded))
            else -> if (english) "Older" else "أقدم"
        }
        grouped.getOrPut(label) { mutableListOf() } += item
    }
    return grouped.map { it.key to it.value }
}

@Composable
private fun PickThumb(item: PickItem, modifier: Modifier, english: Boolean) {
    when (item.kind) {
        PickKind.APP -> {
            val icon = rememberAppIcon(item.packageName)
            if (icon != null) Image(icon, contentDescription = null, modifier = modifier.padding(8.dp), contentScale = ContentScale.Fit)
            else CenterBadge("APK", Color(0xFF2FA36B), 20.sp, modifier)
        }
        PickKind.AUDIO -> {
            val art = rememberThumbnail(item.uri)
            if (art != null) Image(art, contentDescription = null, modifier = modifier, contentScale = ContentScale.Crop)
            else CenterBadge("♫", Color(0xFFF59F00), 22.sp, modifier)
        }
        else -> {
            val thumb = rememberThumbnail(item.uri)
            if (thumb != null) Image(thumb, contentDescription = null, modifier = modifier, contentScale = ContentScale.Crop)
            else {
                val badge = fileBadge(item.name, english)
                CenterBadge(badge.symbol, badge.color, if (badge.symbol.length > 1) 14.sp else 22.sp, modifier)
            }
        }
    }
}

@Composable
private fun CenterBadge(symbol: String, color: Color, fontSize: androidx.compose.ui.unit.TextUnit, modifier: Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Box(Modifier.size(38.dp).clip(CircleShape).background(color.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
            Text(symbol, color = color, fontSize = fontSize, fontWeight = FontWeight.ExtraBold)
        }
    }
}

@Composable
private fun PickCheck(selected: Boolean, modifier: Modifier = Modifier) {
    val ring = if (Palette.dark) Color.Black.copy(alpha = 0.45f) else Color.Black.copy(alpha = 0.35f)
    Canvas(modifier.size(22.dp)) {
        val radius = size.minDimension / 2f
        drawCircle(if (selected) Palette.primary else Color.White.copy(alpha = 0.85f), radius = radius)
        if (selected) {
            drawCircle(Palette.primary, radius = radius - 1.5.dp.toPx())
            val path = Path().apply {
                moveTo(size.width * 0.28f, size.height * 0.52f)
                lineTo(size.width * 0.44f, size.height * 0.68f)
                lineTo(size.width * 0.73f, size.height * 0.34f)
            }
            drawPath(path, Color.White, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        } else {
            drawCircle(ring, radius = radius - 1.dp.toPx(), style = Stroke(1.dp.toPx()))
        }
    }
}

@Composable
private fun rememberThumbnail(uri: Uri?, sizePx: Int = 256): ImageBitmap? {
    val context = LocalContext.current
    val state = produceState<ImageBitmap?>(null, uri) {
        value = if (uri == null) null else withContext(Dispatchers.IO) {
            try {
                context.contentResolver.loadThumbnail(uri, android.util.Size(sizePx, sizePx), null)?.asImageBitmap()
            } catch (_: Exception) { null }
        }
    }
    return state.value
}

@Composable
private fun rememberAppIcon(packageName: String?): ImageBitmap? {
    val manager = LocalContext.current.packageManager
    return remember(packageName) {
        if (packageName == null) null else try {
            manager.getApplicationIcon(packageName).toBitmap(128, 128).asImageBitmap()
        } catch (_: Exception) { null }
    }
}

// ---------------------------------------------------------------------------- files tab

@Composable
private fun FolderList(
    folders: List<PickFolder>,
    loading: Boolean,
    english: Boolean,
    onOpenFolder: (PickFolder) -> Unit,
    onBrowseAll: () -> Unit,
    onBrowseFolder: () -> Unit
) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 12.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onBrowseAll, shape = RoundedCornerShape(8.dp), modifier = Modifier.weight(1f).height(40.dp)) {
                    Text(if (english) "Browse all files" else "استعراض كل الملفات", fontSize = 12.sp, maxLines = 1)
                }
                OutlinedButton(onClick = onBrowseFolder, shape = RoundedCornerShape(8.dp), modifier = Modifier.weight(1f).height(40.dp)) {
                    Text(if (english) "Whole folder" else "مجلد كامل", fontSize = 12.sp, maxLines = 1)
                }
            }
        }
        if (loading) {
            item { Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Palette.primary, strokeWidth = 3.dp, modifier = Modifier.size(32.dp)) } }
        } else if (folders.isEmpty()) {
            item { EmptyHint("▤", if (english) "No folders found" else "لم يُعثر على مجلدات",
                if (english) "Use Browse all files to pick any file or folder." else "استخدم استعراض كل الملفات لاختيار أي ملف أو مجلد.") }
        } else {
            items(folders, key = { it.path }) { folder ->
                Row(Modifier.fillMaxWidth().clickable { onOpenFolder(folder) }.padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(46.dp).clip(RoundedCornerShape(8.dp)).background(Palette.primary.copy(alpha = 0.10f))) {
                        val preview = rememberThumbnail(folder.preview, 160)
                        if (preview != null) Image(preview, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("▤", color = Palette.primary, fontSize = 20.sp) }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(folder.name, fontSize = 14.sp, color = Palette.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            if (english) "${folder.count} item(s) · ${humanSize(folder.size)}" else "${folder.count} عنصر · ${humanSize(folder.size)}",
                            fontSize = 11.sp, color = Palette.textSecondary
                        )
                    }
                    Text("›", fontSize = 20.sp, color = Palette.textSecondary)
                }
            }
        }
    }
}

@Composable
private fun PermissionCard(english: Boolean, onGrantPermission: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text("◫", fontSize = 40.sp, color = Palette.primary.copy(alpha = 0.6f))
        Spacer(Modifier.height(10.dp))
        Text(if (english) "Allow access to your files" else "اسمح بالوصول إلى ملفاتك", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Palette.text, textAlign = TextAlign.Center)
        Spacer(Modifier.height(4.dp))
        Text(
            if (english) "SENDRO needs it to show your photos, videos and music. Nothing leaves the phone unless you send it."
            else "يحتاج SENDRO لعرض صورك وفيديوهاتك وموسيقاك. لا شيء يغادر الهاتف إلا ما ترسله.",
            fontSize = 12.sp, color = Palette.textSecondary, textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(14.dp))
        OutlinedButton(onClick = onGrantPermission, shape = RoundedCornerShape(10.dp)) {
            Text(if (english) "Allow" else "السماح", color = Palette.primary)
        }
    }
}

// ---------------------------------------------------------------------------- bottom bar

@Composable
private fun PickerBottomBar(
    english: Boolean,
    gridMode: Boolean,
    count: Int,
    size: Long,
    busy: Boolean,
    onGridChange: (Boolean) -> Unit,
    onShowSelection: () -> Unit,
    onNext: () -> Unit
) {
    Surface(color = Palette.background, shadowElevation = 0.dp) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ViewToggle(gridMode, onGridChange)
            if (count > 0) {
                Text(if (english) "$count selected · ${humanSize(size)}" else "$count محدد · ${humanSize(size)}",
                    fontSize = 11.sp, color = Palette.textSecondary)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = onNext,
                    enabled = count > 0 && !busy,
                    shape = RoundedCornerShape(4.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Palette.primary, contentColor = Color.White,
                        disabledContainerColor = if (Palette.dark) Color(0xFF2A2D30) else Color(0xFFE6E9EC),
                        disabledContentColor = Palette.textSecondary
                    ),
                    modifier = Modifier.weight(1f).height(44.dp)
                ) {
                    if (busy) {
                        CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (english) "Preparing…" else "جارٍ التجهيز…", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    } else {
                        Text(if (english) "Next" else "التالي", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    }
                }
                OutlinedButton(
                    onClick = onShowSelection,
                    enabled = count > 0,
                    shape = RoundedCornerShape(4.dp),
                    modifier = Modifier.weight(1f).height(44.dp)
                ) {
                    Text(
                        if (english) "Selected ($count)" else "محدد ($count)",
                        fontSize = 14.sp, maxLines = 1,
                        color = if (count > 0) Palette.primary else Palette.textSecondary
                    )
                }
            }
        }
    }
}

@Composable
private fun ViewToggle(grid: Boolean, onChange: (Boolean) -> Unit) {
    val track = if (Palette.dark) Color(0xFF26292C) else Color(0xFFE9ECEF)
    Surface(shape = RoundedCornerShape(6.dp), color = track) {
        Row(Modifier.width(140.dp).height(34.dp)) {
            ToggleHalf(selected = grid, tint = Palette.textSecondary, highlight = Palette.primary, icon = { scope, color -> scope.drawGridIcon(color) }) { onChange(true) }
            ToggleHalf(selected = !grid, tint = Palette.textSecondary, highlight = Palette.primary, icon = { scope, color -> scope.drawListIcon(color) }) { onChange(false) }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.ToggleHalf(
    selected: Boolean,
    tint: Color,
    highlight: Color,
    icon: (androidx.compose.ui.graphics.drawscope.DrawScope, Color) -> Unit,
    onClick: () -> Unit
) {
    Box(
        Modifier.height(34.dp).weight(1f).padding(2.dp).clip(RoundedCornerShape(4.dp))
            .background(if (selected) highlight else Color.Transparent)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        val color = if (selected) Color.White else tint
        Canvas(Modifier.size(18.dp)) { icon(this, color) }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawGridIcon(c: Color) {
    val s = size.width * 0.42f
    val r = CornerRadius(1.5.dp.toPx())
    listOf(Offset(0f, 0f), Offset(size.width - s, 0f), Offset(0f, size.height - s), Offset(size.width - s, size.height - s)).forEach {
        drawRoundRect(c, topLeft = it, size = Size(s, s), cornerRadius = r)
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawListIcon(c: Color) {
    val dot = size.width * 0.2f
    repeat(3) { index ->
        val y = size.height * (0.1f + index * 0.33f)
        drawCircle(c, radius = dot / 2, center = Offset(dot / 2, y + dot / 2))
        drawRoundRect(c, topLeft = Offset(dot * 1.6f, y + dot * 0.2f), size = Size(size.width - dot * 1.6f, dot * 0.6f), cornerRadius = CornerRadius(dot / 2))
    }
}

// ---------------------------------------------------------------------------- selection sheet

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SelectionSheet(
    english: Boolean,
    selection: List<PickItem>,
    extraFiles: List<File>,
    busy: Boolean,
    onRemove: (PickItem) -> Unit,
    onRemoveExtra: (Int) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val count = selection.size + extraFiles.size
    val size = selection.sumOf { it.size } + extraFiles.sumOf { it.length() }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = Palette.surface) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (english) "Selected ($count)" else "محدد ($count)", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Palette.text)
                    Text(humanSize(size), fontSize = 12.sp, color = Palette.textSecondary)
                }
                TextButton(onClick = onClear, enabled = !busy) { Text(if (english) "Clear all" else "مسح الكل", color = Color(0xFFE5484D)) }
            }
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                items(selection, key = { it.key }) { item ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)).background(Palette.divider.copy(alpha = 0.5f))) {
                            PickThumb(item, Modifier.fillMaxSize(), english)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(item.name, fontSize = 13.sp, color = Palette.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(humanSize(item.size), fontSize = 11.sp, color = Palette.textSecondary)
                        }
                        Box(Modifier.size(32.dp).clip(CircleShape).clickable { onRemove(item) }, contentAlignment = Alignment.Center) {
                            Text("✕", color = Palette.textSecondary, fontSize = 14.sp)
                        }
                    }
                }
                itemsIndexed(extraFiles) { index, file ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        FileTile(file.name, size = 44.dp, english = english)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(file.name, fontSize = 13.sp, color = Palette.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(humanSize(file.length()), fontSize = 11.sp, color = Palette.textSecondary)
                        }
                        Box(Modifier.size(32.dp).clip(CircleShape).clickable { onRemoveExtra(index) }, contentAlignment = Alignment.Center) {
                            Text("✕", color = Palette.textSecondary, fontSize = 14.sp)
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

// ---------------------------------------------------------------------------- send preparation

@Composable
internal fun SendPrepScreen(
    english: Boolean,
    fileCount: Int,
    totalSize: Long,
    wifiConnected: Boolean,
    permissionMissing: Boolean,
    onOpenWifi: () -> Unit,
    onOpenHotspot: () -> Unit,
    onGrantPermission: () -> Unit,
    onBack: () -> Unit,
    onNext: () -> Unit
) {
    Column(Modifier.fillMaxSize()) {
        SendroTopBar(if (english) "Preparation" else "الاستعدادات", onBack = onBack)
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).weight(1f)) {
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                PrepIllustration(Modifier.width(132.dp).height(92.dp))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(if (english) "Send preparation" else "إرسال الاستعدادات",
                        fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = Palette.text)
                    Text(
                        if (english) "$fileCount file(s) · ${humanSize(totalSize)}" else "$fileCount ملف · ${humanSize(totalSize)}",
                        fontSize = 12.sp, color = Palette.textSecondary
                    )
                }
            }
            Spacer(Modifier.height(22.dp))
            PrepRow(
                symbol = "W",
                done = wifiConnected,
                title = if (english) "Turn on Wi-Fi" else "افتح شبكة WLAN",
                description = if (english) "Wi-Fi is used to connect to your friend and transfer files"
                else "يتم استخدام شبكة WLAN للاتصال بصديقك والنقل",
                button = if (english) "Open" else "فتح",
                onClick = onOpenWifi
            )
            PrepRow(
                symbol = "◉",
                done = false,
                title = if (english) "Turn off hotspot" else "قم بإيقاف تشغيل نقطة الاتصال",
                description = if (english) "Turn off your phone's hotspot to send files"
                else "قم بإيقاف تشغيل نقطة اتصال هاتفك المحمول لإرسال الملفات",
                button = if (english) "Settings" else "الإعدادات",
                onClick = onOpenHotspot
            )
            if (permissionMissing) {
                PrepRow(
                    symbol = "◎",
                    done = false,
                    title = if (english) "Allow nearby devices" else "السماح بالأجهزة القريبة",
                    description = if (english) "Needed to find the other phone. You can still scan its QR code."
                    else "مطلوب للعثور على الهاتف الآخر. ما زال بإمكانك مسح رمز QR.",
                    button = if (english) "Allow" else "سماح",
                    onClick = onGrantPermission
                )
            }
            Text(
                if (english) "Tip: both phones must be on the same Wi-Fi, or use Wi-Fi Direct. If nothing shows, turn off a VPN for a moment."
                else "نصيحة: يجب أن يكون الهاتفان على نفس شبكة Wi-Fi أو استخدم Wi-Fi Direct. إذا لم يظهر شيء فأوقف VPN مؤقتاً.",
                fontSize = 11.sp, color = Palette.textSecondary, modifier = Modifier.padding(top = 18.dp)
            )
        }
        Surface(color = Palette.background) {
            Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp)) {
                Button(
                    onClick = onNext,
                    enabled = fileCount > 0,
                    shape = RoundedCornerShape(6.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Palette.primary, contentColor = Color.White,
                        disabledContainerColor = if (Palette.dark) Color(0xFF2A2D30) else Color(0xFFE6E9EC),
                        disabledContentColor = Palette.textSecondary
                    ),
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) { Text(if (english) "Next" else "التالي", fontSize = 15.sp, fontWeight = FontWeight.Bold) }
            }
        }
    }
}

@Composable
private fun PrepRow(
    symbol: String,
    done: Boolean,
    title: String,
    description: String,
    button: String,
    onClick: () -> Unit
) {
    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(34.dp).clip(CircleShape).background(if (done) Palette.primary else Palette.textSecondary.copy(alpha = 0.35f)),
            contentAlignment = Alignment.Center
        ) {
            Text(if (done) "✓" else symbol, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Palette.text)
            Text(description, fontSize = 12.sp, color = Palette.textSecondary)
        }
        Spacer(Modifier.width(8.dp))
        OutlinedButton(onClick = onClick, shape = RoundedCornerShape(6.dp), contentPadding = PaddingValues(horizontal = 14.dp),
            modifier = Modifier.height(32.dp)) {
            Text(button, color = Palette.primary, fontSize = 12.sp, maxLines = 1)
        }
    }
}

@Composable
private fun PrepIllustration(modifier: Modifier) {
    val primary = Palette.primary
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val blob = Path().apply {
            moveTo(w * 0.06f, h * 0.72f)
            cubicTo(w * 0.0f, h * 0.34f, w * 0.22f, h * 0.06f, w * 0.50f, h * 0.10f)
            cubicTo(w * 0.76f, h * 0.14f, w * 0.97f, h * 0.32f, w * 0.94f, h * 0.68f)
            cubicTo(w * 0.91f, h * 0.95f, w * 0.52f, h * 1.02f, w * 0.22f, h * 0.94f)
            close()
        }
        drawPath(blob, Color(0xFFE8EDF2))
        val px = w * 0.16f; val py = h * 0.16f; val pw = w * 0.32f; val ph = h * 0.62f
        val phoneCorner = CornerRadius(9.dp.toPx())
        drawRoundRect(Color.White, topLeft = Offset(px, py), size = Size(pw, ph), cornerRadius = phoneCorner)
        drawRoundRect(Color(0xFFAEB8C2), topLeft = Offset(px, py), size = Size(pw, ph), cornerRadius = phoneCorner, style = Stroke(2.dp.toPx()))
        repeat(4) { index ->
            drawRoundRect(
                if (index == 0) primary else Color(0xFF8E99A4),
                topLeft = Offset(px + pw * 0.14f, py + ph * (0.14f + index * 0.19f)),
                size = Size(pw * (0.72f - index * 0.10f), ph * 0.07f),
                cornerRadius = CornerRadius(3.dp.toPx())
            )
        }
        drawCircle(Color(0xFF2F6FE0), radius = h * 0.075f, center = Offset(w * 0.66f, h * 0.18f))
        drawRoundRect(Color(0xFF2F6FE0), topLeft = Offset(w * 0.59f, h * 0.28f), size = Size(w * 0.14f, h * 0.44f),
            cornerRadius = CornerRadius(w * 0.07f))
        drawRoundRect(Color(0xFF1E2A3A), topLeft = Offset(w * 0.605f, h * 0.68f), size = Size(w * 0.045f, h * 0.22f), cornerRadius = CornerRadius(3.dp.toPx()))
        drawRoundRect(Color(0xFF1E2A3A), topLeft = Offset(w * 0.67f, h * 0.68f), size = Size(w * 0.045f, h * 0.22f), cornerRadius = CornerRadius(3.dp.toPx()))
        drawLine(Color(0xFF2F6FE0), Offset(w * 0.60f, h * 0.34f), Offset(w * 0.40f, h * 0.42f), strokeWidth = 6.dp.toPx(), cap = StrokeCap.Round)
        val plane = Path().apply {
            moveTo(w * 0.80f, h * 0.14f); lineTo(w * 0.99f, h * 0.03f); lineTo(w * 0.88f, h * 0.26f); lineTo(w * 0.845f, h * 0.155f); close()
        }
        drawPath(plane, primary)
    }
}

private fun pickDuration(ms: Long): String {
    if (ms <= 0) return ""
    val totalSeconds = ms / 1000
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds)
    else String.format(Locale.ROOT, "%d:%02d", minutes, seconds)
}
