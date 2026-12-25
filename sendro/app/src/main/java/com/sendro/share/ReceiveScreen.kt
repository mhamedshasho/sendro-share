package com.sendro.share

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun ReceiveScreen(
    english: Boolean,
    profileName: String,
    running: Boolean,
    qrBitmap: Bitmap?,
    transfers: List<ReceiveTransfer>,
    receivedCount: Int,
    onToggle: () -> Unit,
    onBack: () -> Unit,
    onGoHome: () -> Unit
) {
    Column(Modifier.fillMaxSize()) {
        SendroTopBar(if (english) "Receive" else "استقبال", onBack = onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            PulseRadar(active = running, modifier = Modifier.size(230.dp).padding(top = 4.dp)) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    DeviceAvatar(profileName, size = 78.dp)
                    Pill(if (running) (if (english) "On" else "مفعّل") else (if (english) "Off" else "متوقف"),
                        color = if (running) Palette.primary else Palette.textSecondary)
                }
            }
            Text(profileName, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Palette.text)
            Text(
                if (running) (if (english) "Visible to nearby devices. Files you accept are saved to Downloads/SENDRO."
                else "ظاهر للأجهزة القريبة. تُحفظ الملفات التي تقبلها في Downloads/SENDRO.")
                else (if (english) "Turn on receiving so nearby devices can find you."
                else "فعّل الاستقبال ليتمكن الجهاز القريب من العثور عليك."),
                fontSize = 12.sp, color = Palette.textSecondary, textAlign = TextAlign.Center
            )

            if (running) {
                SendroCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (english) "Pairing QR code" else "رمز الاقتران QR", fontWeight = FontWeight.Bold, color = Palette.text, modifier = Modifier.weight(1f))
                        if (receivedCount > 0) Pill(if (english) "$receivedCount received" else "استُلم $receivedCount", color = Palette.receiverBubble)
                    }
                    Text(
                        if (english) "Can't find each other? The sender can scan this code instead."
                        else "لم تجدوا بعضكم؟ يمكن للمُرسل مسح هذا الرمز بدلاً من ذلك.",
                        fontSize = 11.sp, color = Palette.textSecondary
                    )
                    if (qrBitmap != null) {
                        Image(
                            bitmap = qrBitmap.asImageBitmap(),
                            contentDescription = "SENDRO pairing QR code",
                            modifier = Modifier.fillMaxWidth().height(210.dp),
                            contentScale = ContentScale.Fit
                        )
                    } else {
                        Text(if (english) "Preparing code…" else "جارٍ تجهيز الرمز…", fontSize = 12.sp, color = Palette.textSecondary)
                    }
                }

                if (transfers.isNotEmpty()) {
                    SendroCard {
                        Text(if (english) "Incoming" else "قادم الآن", fontWeight = FontWeight.Bold, color = Palette.text)
                        transfers.forEach { transfer -> TransferRow(transfer, english) }
                    }
                }
            }

            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                PrimaryButton(
                    text = if (running) (if (english) "Turn off" else "إيقاف الاستقبال") else (if (english) "Turn on" else "تشغيل الاستقبال"),
                    modifier = Modifier.fillMaxWidth()
                ) { onToggle() }
                OutlinedButton(
                    onClick = onGoHome,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) { Text(if (english) "Back to home" else "العودة للرئيسية") }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun TransferRow(transfer: ReceiveTransfer, english: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            FileTile(transfer.fileName, size = 34.dp, english = english)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(transfer.fileName, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Palette.text, maxLines = 1)
                Text(
                    if (transfer.pending) (if (english) "Waiting for your approval" else "بانتظار موافقتك")
                    else if (transfer.completed) (if (english) "Saved · " else "تم الحفظ · ") + humanSize(transfer.size)
                    else "${transfer.index + 1}/${transfer.total} · ${humanSize(transfer.size)}",
                    fontSize = 10.sp,
                    color = if (transfer.pending) Palette.receiverBubble else Palette.textSecondary
                )
                Text(if (english) "from " else "من " + transfer.peer, fontSize = 10.sp, color = Palette.textSecondary)
            }
            Text("${(transfer.progress * 100).toInt()}%", fontSize = 12.sp, fontWeight = FontWeight.Bold,
                color = if (transfer.completed) Palette.primary else Palette.text)
        }
        LinearProgressIndicator(
            progress = { transfer.progress },
            modifier = Modifier.fillMaxWidth().height(5.dp),
            color = Palette.primary,
            trackColor = Palette.primary.copy(alpha = 0.12f)
        )
    }
}
