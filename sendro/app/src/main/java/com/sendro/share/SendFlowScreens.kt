package com.sendro.share

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File

// ---------------------------------------------------------------------------- connecting

@Composable
internal fun ConnectScreen(
    english: Boolean,
    fileCount: Int,
    totalSize: Long,
    searching: Boolean,
    nearby: List<NearbyDevice>,
    savedPeers: List<SavedPeer>,
    connectingTo: String?,
    permissionMissing: Boolean,
    message: String,
    onBack: () -> Unit,
    onTapDevice: (NearbyDevice) -> Unit,
    onTapSaved: (SavedPeer) -> Unit,
    onScanQr: () -> Unit,
    onGrantPermission: () -> Unit
) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                SendroTopBar(if (english) "Send" else "إرسال", onBack = onBack)
            }
            Text(
                if (english) "$fileCount file(s) · ${humanSize(totalSize)}" else "$fileCount ملف · ${humanSize(totalSize)}",
                color = Palette.textSecondary, fontSize = 12.sp, modifier = Modifier.padding(end = 16.dp)
            )
        }
        LazyColumn(
            Modifier.fillMaxSize().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    PulseRadar(active = searching && connectingTo == null, modifier = Modifier.size(220.dp)) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (connectingTo != null) {
                                CircularProgressIndicator(modifier = Modifier.size(54.dp), strokeWidth = 5.dp, color = Palette.primary)
                            } else {
                                DeviceAvatar(DeviceIdentity.name(androidx.compose.ui.platform.LocalContext.current), size = 72.dp)
                            }
                            Text(
                                when {
                                    connectingTo != null -> if (english) "Connecting to $connectingTo…" else "جارٍ الاتصال بـ $connectingTo…"
                                    searching -> if (english) "Searching for nearby devices…" else "نبحث عن أجهزة قريبة…"
                                    else -> if (english) "Tap a device to connect" else "اضغط على جهاز للاتصال"
                                },
                                fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Palette.text,
                                textAlign = TextAlign.Center
                            )
                            if (connectingTo != null) {
                                Text(
                                    if (english) "First time? Accept the request on the other phone." else "أول مرة؟ اقبل الطلب على الهاتف الآخر.",
                                    fontSize = 11.sp, color = Palette.textSecondary, textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }
            }

            if (permissionMissing) {
                item {
                    SendroCard {
                        Text(if (english) "Nearby devices permission is needed to find phones." else "يلزم السماح بالوصول إلى الأجهزة القريبة للعثور على الهواتف.",
                            fontSize = 12.sp, color = Palette.text)
                        OutlinedButton(onClick = onGrantPermission, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                            Text(if (english) "Allow nearby devices" else "السماح بالأجهزة القريبة")
                        }
                    }
                }
            }

            if (message.isNotBlank()) {
                item {
                    SendroCard {
                        Text(message, fontSize = 12.sp, color = Palette.textSecondary)
                    }
                }
            }

            item { SectionTitle(if (english) "Nearby devices" else "الأجهزة القريبة") }
            if (nearby.isEmpty()) {
                item {
                    SendroCard {
                        EmptyHint(
                            "◎",
                            if (searching) (if (english) "Looking…" else "جارٍ البحث…") else (if (english) "No devices found yet" else "لم يُعثر على أجهزة بعد"),
                            if (english) "On the other phone tap Receive. Both phones must be near each other."
                            else "على الهاتف الآخر اضغط استقبال. يجب أن يكون الهاتفان قريبين."
                        )
                    }
                }
            } else {
                items(nearby, key = { it.key }) { device ->
                    DeviceRow(
                        name = device.name,
                        subtitle = when {
                            device.savedPeer != null -> if (english) "Saved · one tap, no prompt" else "محفوظ · اتصال بضغطة"
                            device.kind == NearbyKind.DIRECT -> if (english) "Wi-Fi Direct" else "Wi-Fi Direct"
                            else -> if (english) "Same Wi-Fi network" else "على شبكة Wi-Fi نفسها"
                        },
                        highlighted = device.savedPeer != null,
                        enabled = connectingTo == null,
                        onClick = { onTapDevice(device) }
                    )
                }
            }

            if (savedPeers.isNotEmpty()) {
                item { SectionTitle(if (english) "Recent devices" else "أجهزة سابقة") }
                items(savedPeers, key = { "saved-" + it.deviceId }) { peer ->
                    DeviceRow(
                        name = peer.name,
                        subtitle = (if (english) "Last connected " else "آخر اتصال ") + humanAgo(peer.lastSeen, english),
                        highlighted = true,
                        enabled = connectingTo == null,
                        onClick = { onTapSaved(peer) }
                    )
                }
            }

            item {
                Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = onScanQr,
                        enabled = connectingTo == null,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth().height(50.dp)
                    ) { Text(if (english) "Scan QR code" else "مسح رمز QR") }
                    Text(
                        if (english) "Can't find the device? Connect both phones to the same Wi-Fi, or scan the QR code on the receiver."
                        else "لا يظهر الجهاز؟ وصّل الهاتفين بنفس Wi-Fi أو امسح رمز QR على جهاز الاستقبال.",
                        fontSize = 11.sp, color = Palette.textSecondary, textAlign = TextAlign.Center
                    )
                }
            }
            item { Spacer(Modifier.height(20.dp)) }
        }
    }
}

@Composable
private fun DeviceRow(name: String, subtitle: String, highlighted: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Palette.surface)
            .clickable(enabled = enabled, onClick = onClick).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box {
            DeviceAvatar(name, size = 46.dp)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Palette.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, fontSize = 11.sp, color = if (highlighted) Palette.primary else Palette.textSecondary)
        }
        Text("›", fontSize = 22.sp, color = Palette.primary)
    }
}

// ---------------------------------------------------------------------------- transfer

@Composable
internal fun TransferScreen(
    state: SendUiState,
    english: Boolean,
    onAddMore: () -> Unit,
    onDone: () -> Unit,
    onCancel: () -> Unit,
    onBackHome: () -> Unit
) {
    Column(Modifier.fillMaxSize()) {
        SendroTopBar(if (english) "Transfer" else "النقل")
        Column(
            Modifier.fillMaxSize().padding(horizontal = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            DeviceAvatar(state.targetName.ifBlank { "?" }, size = 64.dp)
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    when {
                        state.connected -> if (english) "Connected to ${state.targetName}" else "متصل مع ${state.targetName}"
                        state.phase == SendPhase.CONNECTING -> if (english) "Connecting to ${state.targetName}…" else "جارٍ الاتصال بـ ${state.targetName}…"
                        else -> state.targetName
                    },
                    fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Palette.text, textAlign = TextAlign.Center
                )
                if (state.connected) Pill("${state.transport} · " + if (english) "encrypted" else "مشفّر")
            }

            Box(Modifier.size(210.dp), contentAlignment = Alignment.Center) {
                ProgressRing(progress = state.progress, connecting = state.phase == SendPhase.CONNECTING)
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        if (state.phase == SendPhase.COMPLETE) "✓" else "${(state.progress * 100).toInt()}%",
                        fontSize = if (state.phase == SendPhase.COMPLETE) 52.sp else 34.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = if (state.phase == SendPhase.COMPLETE) Palette.primary else Palette.text
                    )
                    if (state.phase == SendPhase.SENDING) {
                        Text(humanSpeed(state.speed), fontSize = 12.sp, color = Palette.textSecondary)
                    }
                }
            }

            Text(
                when (state.phase) {
                    SendPhase.CONNECTING -> if (english) "Waiting for the other phone… accept the connection if asked." else "بانتظار الهاتف الآخر… اقبل الاتصال إن طُلب."
                    SendPhase.SENDING -> if (english) "Sending ${state.currentIndex + 1} of ${state.currentTotal}: ${state.currentName}"
                    else "إرسال ${state.currentIndex + 1} من ${state.currentTotal}: ${state.currentName}"
                    SendPhase.COMPLETE -> if (english) "Transfer complete · ${state.batchDone} file(s)" else "اكتمل النقل · ${state.batchDone} ملف"
                    SendPhase.FAILED -> state.message ?: (if (english) "Transfer failed" else "فشل النقل")
                    SendPhase.CLOSED -> if (english) "Connection closed" else "أُغلق الاتصال"
                    SendPhase.IDLE -> ""
                },
                fontSize = 13.sp,
                color = when (state.phase) {
                    SendPhase.FAILED -> Color(0xFFE5484D)
                    SendPhase.COMPLETE -> Palette.primary
                    else -> Palette.textSecondary
                },
                textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis
            )

            if (state.files.isNotEmpty()) {
                SendroCard(padding = 8.dp) {
                    LazyColumn(Modifier.heightIn(max = 190.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        items(state.files) { file ->
                            Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                FileTile(file.name, size = 34.dp, english = english)
                                Spacer(Modifier.width(10.dp))
                                Text(file.name, fontSize = 12.sp, color = Palette.text, modifier = Modifier.weight(1f),
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    when (file.state) {
                                        "done" -> "✓"
                                        "sending" -> "…"
                                        "failed" -> "!"
                                        else -> humanSize(file.size)
                                    },
                                    fontSize = 12.sp, fontWeight = FontWeight.Bold,
                                    color = when (file.state) {
                                        "done" -> Palette.primary
                                        "failed" -> Color(0xFFE5484D)
                                        else -> Palette.textSecondary
                                    }
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.weight(1f))
            Row(Modifier.fillMaxWidth().padding(bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                when {
                    state.connected -> {
                        OutlinedButton(
                            onClick = onAddMore,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.weight(1f).height(52.dp)
                        ) { Text(if (english) "Add more files" else "إضافة ملفات") }
                        PrimaryButton(text = if (english) "Done" else "تم", modifier = Modifier.weight(1f)) { onDone() }
                    }
                    state.phase == SendPhase.CONNECTING || state.phase == SendPhase.SENDING -> {
                        OutlinedButton(
                            onClick = onCancel,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth().height(52.dp)
                        ) { Text(if (english) "Cancel" else "إلغاء") }
                    }
                    else -> PrimaryButton(
                        text = if (english) "Back to home" else "العودة للرئيسية",
                        modifier = Modifier.fillMaxWidth()
                    ) { onBackHome() }
                }
            }
        }
    }
}

@Composable
internal fun ProgressRing(progress: Float, connecting: Boolean, modifier: Modifier = Modifier, stroke: Float = 14f) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
            val inset = stroke * 1.5f
            drawArc(
                color = Palette.primary.copy(alpha = 0.12f),
                startAngle = 0f, sweepAngle = 360f, useCenter = false,
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = stroke * density, cap = androidx.compose.ui.graphics.StrokeCap.Round),
                topLeft = androidx.compose.ui.geometry.Offset(inset, inset),
                size = androidx.compose.ui.geometry.Size(size.width - inset * 2, size.height - inset * 2)
            )
            drawArc(
                brush = Brush.sweepGradient(listOf(Palette.primary, Palette.primaryDeep, Palette.primary)),
                startAngle = -90f, sweepAngle = if (connecting) 60f else 360f * progress.coerceIn(0f, 1f),
                useCenter = false,
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = stroke * density, cap = androidx.compose.ui.graphics.StrokeCap.Round),
                topLeft = androidx.compose.ui.geometry.Offset(inset, inset),
                size = androidx.compose.ui.geometry.Size(size.width - inset * 2, size.height - inset * 2)
            )
        }
    }
}
