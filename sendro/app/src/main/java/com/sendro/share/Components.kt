package com.sendro.share

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.math.abs

/** Expanding rings used while searching, receiving or connecting. */
@Composable
internal fun PulseRadar(
    active: Boolean,
    modifier: Modifier = Modifier,
    color: Color = Palette.primary,
    content: @Composable BoxScope.() -> Unit
) {
    val transition = rememberInfiniteTransition(label = "radar")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2600, easing = LinearEasing), RepeatMode.Restart),
        label = "phase"
    )
    val rotation by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(3200, easing = LinearEasing), RepeatMode.Restart),
        label = "rotation"
    )
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val radius = size.minDimension / 2f
            if (active) {
                repeat(3) { index ->
                    val progress = (phase + index / 3f) % 1f
                    drawCircle(
                        color = color.copy(alpha = (1f - progress) * 0.40f),
                        radius = radius * (0.30f + progress * 0.68f),
                        style = Stroke(width = 2.dp.toPx())
                    )
                }
                rotate(rotation, pivot = center) {
                    drawArc(
                        brush = Brush.sweepGradient(
                            0f to Color.Transparent,
                            0.12f to color.copy(alpha = 0.28f),
                            0.24f to Color.Transparent,
                            1f to Color.Transparent
                        ),
                        startAngle = -45f,
                        sweepAngle = 90f,
                        useCenter = true
                    )
                }
            } else {
                drawCircle(color.copy(alpha = 0.06f), radius = radius * 0.95f)
                drawCircle(color.copy(alpha = 0.12f), radius = radius * 0.62f, style = Stroke(1.5.dp.toPx()))
            }
        }
        Box(contentAlignment = Alignment.Center, content = content)
    }
}

private val AvatarPalette = listOf(
    0xFF5B8DEF, 0xFF00A57A, 0xFFF59F00, 0xFFE5484D, 0xFF8E5BE8,
    0xFF0EA5C6, 0xFFEC6A3A, 0xFF2FA36B, 0xFFD6409F, 0xFF64748B
)

private fun avatarColor(name: String): Long {
    var hash = 0
    name.forEach { hash = hash * 31 + it.code }
    return AvatarPalette[abs(hash) % AvatarPalette.size]
}

@Composable
internal fun DeviceAvatar(name: String, size: Dp = 52.dp, highlight: Boolean = false) {
    val base = Color(avatarColor(name))
    val letter = name.trim().firstOrNull()?.uppercase() ?: "?"
    Box(
        modifier = Modifier.size(size).clip(CircleShape)
            .background(Brush.linearGradient(listOf(base.copy(alpha = 0.85f), base))),
        contentAlignment = Alignment.Center
    ) {
        Text(letter, color = Color.White, fontWeight = FontWeight.Bold, fontSize = (size.value * 0.42f).sp)
    }
    if (highlight) {
        // Small online dot
    }
}

@Composable
internal fun OnlineDot(modifier: Modifier = Modifier) {
    Box(modifier.size(13.dp).clip(CircleShape).background(Palette.surface), contentAlignment = Alignment.Center) {
        Box(Modifier.size(9.dp).clip(CircleShape).background(Palette.primary))
    }
}

@Composable
internal fun BackGlyph() {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Text(if (rtl) "→" else "←", fontSize = 22.sp, color = Palette.text)
}

@Composable
internal fun SendroTopBar(
    title: String,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {}
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (onBack != null) {
            Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onBack), contentAlignment = Alignment.Center) {
                BackGlyph()
            }
        } else {
            Spacer(Modifier.width(14.dp))
        }
        Text(
            title,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            color = Palette.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        actions()
        Spacer(Modifier.width(8.dp))
    }
}

@Composable
internal fun SendroCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    padding: Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val base = modifier.fillMaxWidth()
    Surface(
        modifier = if (onClick != null) base.clickable(onClick = onClick) else base,
        shape = RoundedCornerShape(20.dp),
        color = Palette.surface,
        shadowElevation = if (Palette.dark) 0.dp else 1.dp
    ) {
        Column(Modifier.fillMaxWidth().padding(padding), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable
internal fun SectionTitle(text: String, trailing: @Composable (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = Palette.text, modifier = Modifier.weight(1f))
        trailing?.invoke()
    }
}

@Composable
internal fun CircleAction(
    label: String,
    symbol: String,
    color: Color,
    subtitle: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            Modifier.size(104.dp).clip(CircleShape)
                .background(Brush.linearGradient(listOf(color, color.copy(alpha = 0.78f))))
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Text(symbol, color = Color.White, fontSize = 46.sp, fontWeight = FontWeight.Bold)
        }
        Text(label, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = Palette.text)
        if (subtitle != null) Text(subtitle, fontSize = 11.sp, color = Palette.textSecondary)
    }
}

@Composable
internal fun Pill(text: String, color: Color = Palette.primary, background: Color = color.copy(alpha = 0.12f)) {
    Surface(shape = RoundedCornerShape(50), color = background) {
        Text(text, color = color, fontSize = 10.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp), maxLines = 1)
    }
}

internal data class FileBadge(val symbol: String, val label: String, val color: Color)

internal fun fileBadge(fileName: String, english: Boolean): FileBadge {
    val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
    return when (ext) {
        "jpg", "jpeg", "png", "webp", "gif", "heic", "bmp" -> FileBadge("▧", if (english) "Photo" else "صورة", Color(0xFF00A57A))
        "mp4", "mkv", "mov", "webm", "3gp", "avi" -> FileBadge("▶", if (english) "Video" else "فيديو", Color(0xFF8E5BE8))
        "mp3", "wav", "m4a", "ogg", "flac", "aac" -> FileBadge("♫", if (english) "Audio" else "صوت", Color(0xFFF59F00))
        "pdf" -> FileBadge("PDF", "PDF", Color(0xFFE5484D))
        "zip", "rar", "7z", "tar", "gz" -> FileBadge("ZIP", if (english) "Archive" else "مضغوط", Color(0xFF64748B))
        "apk", "aab", "xapk" -> FileBadge("APK", if (english) "App" else "تطبيق", Color(0xFF2FA36B))
        "doc", "docx", "txt", "rtf" -> FileBadge("DOC", if (english) "Document" else "مستند", Color(0xFF5B8DEF))
        "xls", "xlsx", "csv" -> FileBadge("XLS", if (english) "Sheet" else "جدول", Color(0xFF0EA5C6))
        "ppt", "pptx" -> FileBadge("PPT", if (english) "Slides" else "عرض", Color(0xFFEC6A3A))
        else -> FileBadge("◫", if (english) "File" else "ملف", Color(0xFF64748B))
    }
}

@Composable
internal fun FileTile(fileName: String, size: Dp = 44.dp, english: Boolean) {
    val badge = fileBadge(fileName, english)
    val fontSize = if (badge.symbol.length > 1) (size.value * 0.28f).sp else (size.value * 0.44f).sp
    Box(
        Modifier.size(size).clip(RoundedCornerShape(12.dp)).background(badge.color.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center
    ) {
        Text(badge.symbol, color = badge.color, fontWeight = FontWeight.ExtraBold, fontSize = fontSize)
    }
}

@Composable
internal fun EmptyHint(symbol: String, title: String, subtitle: String? = null) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(symbol, fontSize = 34.sp, color = Palette.primary.copy(alpha = 0.55f))
        Text(title, color = Palette.textSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        if (subtitle != null) Text(subtitle, color = Palette.textSecondary, fontSize = 11.sp)
    }
}

@Suppress("unused")
private val Origin = Offset.Zero
