package com.pdns.switcher

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object Brand {
    val Indigo = Color(0xFF4F46E5)
    val Violet = Color(0xFF7C3AED)
    val Magenta = Color(0xFFC026D3)
    val Rose = Color(0xFFE11D74)

    val headerGradient = Brush.linearGradient(listOf(Indigo, Violet, Magenta))
}

enum class ToolAccent(val start: Color, val end: Color) {
    Dns(Color(0xFF0EA5E9), Color(0xFF4F46E5)),
    Timeout(Color(0xFFF59E0B), Color(0xFFEF4444)),
    Qr(Color(0xFF10B981), Color(0xFF0D9488)),
    Status(Color(0xFFEC4899), Color(0xFFF97316)),
    Splitter(Color(0xFF8B5CF6), Color(0xFFD946EF)),
    ScreenTime(Color(0xFF14B8A6), Color(0xFF6366F1)),
    Chat(Color(0xFF84CC16), Color(0xFF16A34A)),
    Notifications(Color(0xFFE11D48), Color(0xFF9333EA)),
    Pdf(Color(0xFFF87171), Color(0xFFB91C1C)),
    CallRecordings(Color(0xFF34D399), Color(0xFF0891B2)),
    ImageClean(Color(0xFF22D3EE), Color(0xFF2563EB)),
    Battery(Color(0xFF22C55E), Color(0xFFCA8A04)),
    AppManager(Color(0xFF64748B), Color(0xFF0EA5E9)),
    DeviceInfo(Color(0xFF6366F1), Color(0xFF06B6D4)),
    StorageCleanup(Color(0xFFF97316), Color(0xFFDB2777)),
    ;

    val brush get() = Brush.linearGradient(listOf(start, end))
}

private val LightColors = lightColorScheme(
    primary = Color(0xFF5141D9),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE5E0FF),
    onPrimaryContainer = Color(0xFF170A5C),
    secondary = Color(0xFFC0266D),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFD9E4),
    onSecondaryContainer = Color(0xFF3E0021),
    tertiary = Color(0xFF00838F),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFC6F1F4),
    onTertiaryContainer = Color(0xFF002023),
    background = Color(0xFFF6F5FB),
    onBackground = Color(0xFF1A1A24),
    surface = Color(0xFFF6F5FB),
    onSurface = Color(0xFF1A1A24),
    surfaceVariant = Color(0xFFE6E3F0),
    onSurfaceVariant = Color(0xFF5B5970),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFFBFAFF),
    surfaceContainer = Color(0xFFF1EFF8),
    surfaceContainerHigh = Color(0xFFFFFFFF),
    surfaceContainerHighest = Color(0xFFFFFFFF),
    outline = Color(0xFF8A879C),
    outlineVariant = Color(0xFFDAD7E6),
    error = Color(0xFFBA1A1A),
    errorContainer = Color(0xFFFFE2DE),
    onErrorContainer = Color(0xFF5C0A0A),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFBDB3FF),
    onPrimary = Color(0xFF24138A),
    primaryContainer = Color(0xFF3B2DB8),
    onPrimaryContainer = Color(0xFFE5E0FF),
    secondary = Color(0xFFFFB0CB),
    onSecondary = Color(0xFF5F0036),
    secondaryContainer = Color(0xFF8A1C50),
    onSecondaryContainer = Color(0xFFFFD9E4),
    tertiary = Color(0xFF6ADBE5),
    onTertiary = Color(0xFF00363B),
    tertiaryContainer = Color(0xFF004F56),
    onTertiaryContainer = Color(0xFFC6F1F4),
    background = Color(0xFF0E0D16),
    onBackground = Color(0xFFE7E5F2),
    surface = Color(0xFF0E0D16),
    onSurface = Color(0xFFE7E5F2),
    surfaceVariant = Color(0xFF2A2838),
    onSurfaceVariant = Color(0xFFB4B1C6),
    surfaceContainerLowest = Color(0xFF0A0911),
    surfaceContainerLow = Color(0xFF15141F),
    surfaceContainer = Color(0xFF1A1925),
    surfaceContainerHigh = Color(0xFF201F2C),
    surfaceContainerHighest = Color(0xFF1D1C29),
    outline = Color(0xFF8E8BA2),
    outlineVariant = Color(0xFF34323F),
    errorContainer = Color(0xFF5A1414),
    onErrorContainer = Color(0xFFFFDAD5),
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

private val AppTypography = Typography().run {
    copy(
        headlineLarge = headlineLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
        headlineSmall = headlineSmall.copy(fontWeight = FontWeight.SemiBold),
        titleLarge = titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.SemiBold),
        labelLarge = labelLarge.copy(fontWeight = FontWeight.SemiBold),
    )
}

@Composable
fun FtTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors,
        shapes = AppShapes,
        typography = AppTypography,
        content = content,
    )
}
