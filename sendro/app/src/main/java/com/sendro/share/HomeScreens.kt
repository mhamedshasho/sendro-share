package com.sendro.share

import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// ---------------------------------------------------------------------------- home

@Composable
internal fun HomeScreen(
    profileName: String,
    english: Boolean,
    receiving: Boolean,
    history: List<TransferHistoryEntry>,
    onSend: () -> Unit,
    onReceive: () -> Unit,
    onSettings: () -> Unit,
    onViewRecords: () -> Unit
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Image(painterResource(R.drawable.ic_sendro), contentDescription = "SENDRO", modifier = Modifier.size(38.dp))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("SENDRO", fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = Palette.text, letterSpacing = 0.6.sp)
                Text(
                    if (receiving) (if (english) "Visible to nearby devices" else "ظاهر للأجهزة القريبة")
                    else (if (english) "Hello, " else "مرحباً، ") + profileName,
                    fontSize = 12.sp,
                    color = if (receiving) Palette.primary else Palette.textSecondary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            Box(
                Modifier.size(42.dp).clip(CircleShape).background(Palette.surface).clickable(onClick = onSettings),
                contentAlignment = Alignment.Center
            ) { Text("⚙", fontSize = 20.sp, color = Palette.text) }
        }

        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.fillMaxWidth().padding(vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            CircleAction(
                label = if (english) "Send" else "إرسال",
                symbol = "↑",
                color = Palette.primary,
                subtitle = if (english) "Pick files, tap a device" else "اختر الملفات والجهاز",
                onClick = onSend
            )
            CircleAction(
                label = if (english) "Receive" else "استقبال",
                symbol = "↓",
                color = Palette.receiverBubble,
                subtitle = if (receiving) (if (english) "Turned on" else "مفعّل") else (if (english) "Show your QR code" else "اعرض رمز QR"),
                onClick = onReceive
            )
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            Pill(if (english) "No ads" else "بدون إعلانات")
            Spacer(Modifier.width(6.dp))
            Pill(if (english) "Encrypted" else "مشفّر", color = Color(0xFF5B8DEF))
            Spacer(Modifier.width(6.dp))
            Pill(if (english) "Offline" else "بدون إنترنت", color = Palette.receiverBubble)
        }

        Spacer(Modifier.height(4.dp))
        SectionTitle(if (english) "Recent transfers" else "آخر عمليات النقل") {
            TextButton(onClick = onViewRecords) { Text(if (english) "See all" else "عرض الكل", color = Palette.primary, fontSize = 12.sp) }
        }
        if (history.isEmpty()) {
            SendroCard {
                EmptyHint(
                    "⇅",
                    if (english) "Nothing yet" else "لا توجد عمليات بعد",
                    if (english) "Files you send and receive appear here" else "ستظهر هنا الملفات التي ترسلها وتستلمها"
                )
            }
        } else {
            SendroCard(padding = 6.dp) {
                history.take(4).forEach { entry -> HistoryRow(entry, english) }
            }
        }
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun HistoryRow(entry: TransferHistoryEntry, english: Boolean) {
    val sent = entry.direction == "out"
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(36.dp).clip(RoundedCornerShape(11.dp))
                .background(if (sent) Palette.primarySoft else Color(0xFFFFF0D9)),
            contentAlignment = Alignment.Center
        ) {
            Text(if (sent) "↑" else "↓", fontSize = 18.sp, fontWeight = FontWeight.Bold,
                color = if (sent) Palette.primary else Color(0xFFD98A0B))
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(entry.name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Palette.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(
                    if (sent) (if (english) "Sent" else "أُرسل") else (if (english) "Received" else "استُلم"),
                    entry.peer,
                    humanSize(entry.sizeBytes)
                ).joinToString(" · "),
                fontSize = 11.sp, color = Palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
        Text(humanAgo(entry.timestamp, english), fontSize = 10.sp, color = Palette.textSecondary)
    }
}

// ---------------------------------------------------------------------------- bottom bar

@Composable
internal fun BottomBar(selected: String, english: Boolean, onSelect: (String) -> Unit) {
    Surface(color = Palette.surface, shadowElevation = 10.dp) {
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            BottomItem("home", "⌂", if (english) "Home" else "الرئيسية", selected, onSelect)
            BottomItem("records", "⇅", if (english) "Records" else "السجل", selected, onSelect)
            BottomItem("files", "▤", if (english) "Files" else "الملفات", selected, onSelect)
            BottomItem("me", "◉", if (english) "Me" else "حسابي", selected, onSelect)
        }
    }
}

@Composable
private fun BottomItem(key: String, glyph: String, label: String, selected: String, onSelect: (String) -> Unit) {
    val active = selected == key
    Column(
        Modifier.width(76.dp).clip(RoundedCornerShape(14.dp)).clickable { onSelect(key) }.padding(vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(glyph, fontSize = 20.sp, color = if (active) Palette.primary else Palette.textSecondary)
        Text(label, fontSize = 10.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
            color = if (active) Palette.primary else Palette.textSecondary)
    }
}

// ---------------------------------------------------------------------------- records

@Composable
internal fun RecordsScreen(history: List<TransferHistoryEntry>, english: Boolean, onClear: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        SendroTopBar(if (english) "Records" else "سجل النقل") {
            if (history.isNotEmpty()) TextButton(onClick = onClear) {
                Text(if (english) "Clear" else "مسح", color = Color(0xFFE5484D), fontSize = 13.sp)
            }
        }
        if (history.isEmpty()) {
            EmptyHint("⇅", if (english) "No transfers yet" else "لا توجد عمليات بعد")
        } else {
            LazyColumn(
                Modifier.fillMaxSize().padding(horizontal = 14.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                items(history) { entry ->
                    Surface(shape = RoundedCornerShape(16.dp), color = Palette.surface) { HistoryRow(entry, english) }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------- received files

internal data class ReceivedFile(val name: String, val size: Long, val dateAdded: Long, val mime: String?, val uri: Uri)

internal fun loadReceivedFiles(context: Context): List<ReceivedFile> = try {
    val projection = arrayOf(
        MediaStore.Downloads._ID, MediaStore.Downloads.DISPLAY_NAME,
        MediaStore.Downloads.SIZE, MediaStore.Downloads.DATE_ADDED, MediaStore.Downloads.MIME_TYPE
    )
    context.contentResolver.query(
        MediaStore.Downloads.EXTERNAL_CONTENT_URI, projection,
        "${MediaStore.Downloads.RELATIVE_PATH}=?", arrayOf("Download/SENDRO/"),
        "${MediaStore.Downloads.DATE_ADDED} DESC"
    )?.use { cursor ->
        val nameIndex = cursor.getColumnIndexOrThrow(MediaStore.Downloads.DISPLAY_NAME)
        val sizeIndex = cursor.getColumnIndexOrThrow(MediaStore.Downloads.SIZE)
        val dateIndex = cursor.getColumnIndexOrThrow(MediaStore.Downloads.DATE_ADDED)
        val mimeIndex = cursor.getColumnIndexOrThrow(MediaStore.Downloads.MIME_TYPE)
        val idIndex = cursor.getColumnIndexOrThrow(MediaStore.Downloads._ID)
        val list = mutableListOf<ReceivedFile>()
        while (cursor.moveToNext() && list.size < 300) {
            val id = cursor.getLong(idIndex)
            list += ReceivedFile(
                name = cursor.getString(nameIndex) ?: "file",
                size = cursor.getLong(sizeIndex),
                dateAdded = cursor.getLong(dateIndex) * 1000L,
                mime = cursor.getString(mimeIndex),
                uri = android.content.ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id)
            )
        }
        list
    } ?: emptyList()
} catch (_: Exception) {
    emptyList()
}

@Composable
internal fun ReceivedFilesScreen(english: Boolean, refreshKey: Int, onOpen: (ReceivedFile) -> Unit) {
    val context = LocalContext.current
    var files by remember { mutableStateOf<List<ReceivedFile>>(emptyList()) }
    LaunchedEffect(refreshKey) {
        files = withContext(Dispatchers.IO) { loadReceivedFiles(context) }
    }
    Column(Modifier.fillMaxSize()) {
        SendroTopBar(if (english) "Received files" else "الملفات المستلمة")
        if (files.isEmpty()) {
            EmptyHint("▤", if (english) "No received files yet" else "لم تُستلم ملفات بعد",
                if (english) "Saved to Downloads/SENDRO" else "تُحفظ في Downloads/SENDRO")
        } else {
            LazyColumn(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                items(files) { file ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Palette.surface)
                            .clickable { onOpen(file) }.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FileTile(file.name, english = english)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(file.name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Palette.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${humanSize(file.size)} · ${humanAgo(file.dateAdded, english)}", fontSize = 11.sp, color = Palette.textSecondary)
                        }
                        Text("›", fontSize = 20.sp, color = Palette.textSecondary)
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------- me

@Composable
internal fun MeScreen(
    profileName: String,
    english: Boolean,
    savedPeers: List<SavedPeer>,
    versionName: String,
    onNameChange: (String) -> Unit,
    onLanguageChange: (Boolean) -> Unit,
    onThemeChange: (String) -> Unit,
    onForgetPeer: (SavedPeer) -> Unit
) {
    var nameDraft by remember(profileName) { mutableStateOf(profileName) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        SendroTopBar(if (english) "Me" else "حسابي")
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            SendroCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    DeviceAvatar(profileName, size = 58.dp)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(profileName, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Palette.text)
                        Text(
                            if (english) "This name is shown to nearby devices" else "يظهر هذا الاسم للأجهزة القريبة",
                            fontSize = 11.sp, color = Palette.textSecondary
                        )
                    }
                }
                OutlinedTextField(
                    value = nameDraft,
                    onValueChange = { nameDraft = it.take(28) },
                    label = { Text(if (english) "Device name" else "اسم الجهاز") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = { onNameChange(nameDraft.trim().ifBlank { profileName }) },
                    enabled = nameDraft.trim().isNotBlank() && nameDraft.trim() != profileName,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) { Text(if (english) "Save name" else "حفظ الاسم") }
            }

            SendroCard {
                Text(if (english) "Language" else "اللغة", fontWeight = FontWeight.Bold, color = Palette.text)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChoiceChip("العربية", selected = !english) { onLanguageChange(false) }
                    ChoiceChip("English", selected = english) { onLanguageChange(true) }
                }
            }

            SendroCard {
                Text(if (english) "Appearance" else "المظهر", fontWeight = FontWeight.Bold, color = Palette.text)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    SendroThemes.forEach { theme ->
                        val selected = Palette.key == theme.key
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(
                                Modifier.size(40.dp).clip(CircleShape)
                                    .background(Brush.linearGradient(listOf(theme.primary, theme.primaryDeep)))
                                    .border(if (selected) 3.dp else 1.dp, if (selected) Palette.text else Palette.divider, CircleShape)
                                    .clickable { onThemeChange(theme.key) }
                            )
                            Text(theme.label, fontSize = 10.sp, color = Palette.textSecondary)
                        }
                    }
                }
            }

            SendroCard {
                Text(if (english) "Saved devices" else "الأجهزة المحفوظة", fontWeight = FontWeight.Bold, color = Palette.text)
                Text(
                    if (english) "Devices you connected to before. Tap one to send again without scanning a QR code."
                    else "الأجهزة التي اتصلت بها سابقاً. اضغط عليها للإرسال مجدداً دون مسح QR.",
                    fontSize = 11.sp, color = Palette.textSecondary
                )
                if (savedPeers.isEmpty()) {
                    Text(if (english) "None yet" else "لا يوجد بعد", fontSize = 12.sp, color = Palette.textSecondary)
                } else {
                    savedPeers.forEach { peer ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            DeviceAvatar(peer.name, size = 36.dp)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(peer.name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Palette.text)
                                Text(
                                    (if (english) "${peer.transfers} files · " else "${peer.transfers} ملف · ") + humanAgo(peer.lastSeen, english),
                                    fontSize = 10.sp, color = Palette.textSecondary
                                )
                            }
                            TextButton(onClick = { onForgetPeer(peer) }) {
                                Text(if (english) "Forget" else "نسيان", color = Color(0xFFE5484D), fontSize = 11.sp)
                            }
                        }
                    }
                }
            }

            SendroCard {
                Text(if (english) "About SENDRO" else "حول SENDRO", fontWeight = FontWeight.Bold, color = Palette.text)
                listOf(
                    if (english) "No ads, no games, no accounts, no cloud." else "بدون إعلانات أو ألعاب أو حسابات أو سحابة.",
                    if (english) "Wi-Fi transfers are encrypted with AES-256-GCM and an ECDH key exchange." else "نقل Wi-Fi مشفّر بـ AES-256-GCM مع تبادل مفاتيح ECDH.",
                    if (english) "Every incoming file needs your approval." else "كل ملف وارد يحتاج إلى موافقتك.",
                    if (english) "Received files are saved in Downloads/SENDRO." else "تُحفظ الملفات المستلمة في Downloads/SENDRO."
                ).forEach { line ->
                    Row {
                        Text("✓", color = Palette.primary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(8.dp))
                        Text(line, fontSize = 12.sp, color = Palette.textSecondary)
                    }
                }
                Text("${if (english) "Version" else "الإصدار"} $versionName", fontSize = 11.sp, color = Palette.textSecondary)
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
internal fun ChoiceChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(50),
        color = if (selected) Palette.primary else Palette.surface,
        border = androidx.compose.foundation.BorderStroke(1.dp, if (selected) Palette.primary else Palette.divider),
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Text(
            label,
            color = if (selected) Color.White else Palette.text,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp)
        )
    }
}

@Composable
internal fun PrimaryButton(text: String, enabled: Boolean = true, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(52.dp),
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Palette.primary, contentColor = Color.White)
    ) { Text(text, fontSize = 15.sp, fontWeight = FontWeight.Bold) }
}

@Composable
internal fun ScreenScaffold(bottom: String?, english: Boolean, onBottom: (String) -> Unit, content: @Composable () -> Unit) {
    Surface(Modifier.fillMaxSize(), color = Palette.background) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Box(Modifier.weight(1f).then(if (bottom == null) Modifier.navigationBarsPadding() else Modifier)) { content() }
            if (bottom != null) BottomBar(bottom, english, onBottom)
        }
    }
}

@Suppress("unused")
private val UnusedMaterial = MaterialTheme
