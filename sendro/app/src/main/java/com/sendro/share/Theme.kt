package com.sendro.share

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

/** Clean sharing-app look: white cards, one strong accent, big round buttons. */
internal data class SendroPalette(
    val key: String,
    val label: String,
    val primary: Color,
    val primaryDeep: Color,
    val primarySoft: Color,
    val background: Color,
    val surface: Color,
    val text: Color,
    val textSecondary: Color,
    val divider: Color,
    val dark: Boolean,
    val senderBubble: Color,
    val receiverBubble: Color
)

internal val ClassicPalette = SendroPalette(
    key = "classic",
    label = "SENDRO",
    primary = Color(0xFF00A57A),
    primaryDeep = Color(0xFF007E5E),
    primarySoft = Color(0xFFDDF4EC),
    background = Color(0xFFF4F7F5),
    surface = Color.White,
    text = Color(0xFF1C2321),
    textSecondary = Color(0xFF7A8580),
    divider = Color(0xFFE8ECEA),
    dark = false,
    senderBubble = Color(0xFF00A57A),
    receiverBubble = Color(0xFFFFB84D)
)

internal val RedPalette = ClassicPalette.copy(
    key = "white_red", label = "أحمر", primary = Color(0xFFD62828), primaryDeep = Color(0xFFB51F2B),
    primarySoft = Color(0xFFFDE3E3), background = Color(0xFFFFF6F6), senderBubble = Color(0xFFD62828),
    receiverBubble = Color(0xFFE04444)
)

internal val BluePalette = ClassicPalette.copy(
    key = "blue_white", label = "أزرق", primary = Color(0xFF1557A6), primaryDeep = Color(0xFF0E3F7A),
    primarySoft = Color(0xFFDDEBFA), background = Color(0xFFF2F7FD), senderBubble = Color(0xFF1557A6),
    receiverBubble = Color(0xFF2878D0)
)

internal val DarkPalette = SendroPalette(
    key = "black_red",
    label = "داكن",
    primary = Color(0xFFE04444),
    primaryDeep = Color(0xFFF26A6A),
    primarySoft = Color(0xFF3A2224),
    background = Color(0xFF0F1011),
    surface = Color(0xFF1C1E20),
    text = Color(0xFFF2F3F4),
    textSecondary = Color(0xFF9AA0A6),
    divider = Color(0xFF2A2D30),
    dark = true,
    senderBubble = Color(0xFFE04444),
    receiverBubble = Color(0xFF8C6D2F)
)

internal val SendroThemes = listOf(ClassicPalette, RedPalette, BluePalette, DarkPalette)

/** Global because the theme applies to the whole app and is restored from prefs. */
internal var sendroPalette by mutableStateOf(ClassicPalette)

internal val Palette: SendroPalette get() = sendroPalette

internal fun paletteFor(key: String?): SendroPalette = SendroThemes.firstOrNull { it.key == key } ?: ClassicPalette

@Composable
internal fun SendroTheme(palette: SendroPalette, content: @Composable () -> Unit) {
    val scheme = if (palette.dark) {
        darkColorScheme(
            primary = palette.primary,
            onPrimary = Color.White,
            primaryContainer = palette.primarySoft,
            onPrimaryContainer = palette.text,
            background = palette.background,
            onBackground = palette.text,
            surface = palette.surface,
            onSurface = palette.text,
            surfaceVariant = palette.divider,
            onSurfaceVariant = palette.textSecondary,
            secondary = palette.primaryDeep,
            outline = palette.divider
        )
    } else {
        lightColorScheme(
            primary = palette.primary,
            onPrimary = Color.White,
            primaryContainer = palette.primarySoft,
            onPrimaryContainer = palette.primaryDeep,
            background = palette.background,
            onBackground = palette.text,
            surface = palette.surface,
            onSurface = palette.text,
            surfaceVariant = palette.divider,
            onSurfaceVariant = palette.textSecondary,
            secondary = palette.primaryDeep,
            outline = palette.divider
        )
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

/** Human-readable size without a Context, for use in services and composables alike. */
internal fun humanSize(size: Long): String = when {
    size >= 1_073_741_824L -> "%.2f GB".format(size / 1_073_741_824.0)
    size >= 1_048_576L -> "%.1f MB".format(size / 1_048_576.0)
    size >= 1024L -> "%.1f KB".format(size / 1024.0)
    else -> "$size B"
}

internal fun humanSpeed(bytesPerSecond: Long): String =
    if (bytesPerSecond <= 0) "" else humanSize(bytesPerSecond) + "/s"

internal fun humanAgo(timestamp: Long, english: Boolean): String {
    val delta = (System.currentTimeMillis() - timestamp).coerceAtLeast(0L) / 1000L
    return when {
        delta < 60 -> if (english) "just now" else "الآن"
        delta < 3600 -> {
            val minutes = delta / 60
            if (english) "${minutes}m ago" else "منذ ${minutes} د"
        }
        delta < 86_400 -> {
            val hours = delta / 3600
            if (english) "${hours}h ago" else "منذ ${hours} س"
        }
        else -> java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT)
            .format(java.util.Date(timestamp))
    }
}
