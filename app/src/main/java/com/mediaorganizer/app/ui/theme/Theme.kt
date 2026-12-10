package com.mediaorganizer.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight

object AppColors {
    val Success = Color(0xFF35C98B)
    val Error = Color(0xFFFF5B65)
    val Warning = Color(0xFFFFB547)
    val Accent = Color(0xFF6C8CFF)
    val AccentAlt = Color(0xFF8E7CFF)
}

private val DarkScheme = darkColorScheme(
    primary = AppColors.Accent,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF26304F),
    onPrimaryContainer = Color(0xFFDDE3FF),
    secondary = Color(0xFF9AA6CF),
    onSecondary = Color(0xFF101114),
    secondaryContainer = Color(0xFF26304F),
    onSecondaryContainer = Color(0xFFDDE3FF),
    background = Color(0xFF101114),
    onBackground = Color(0xFFEDEEF1),
    surface = Color(0xFF1B1D22),
    onSurface = Color(0xFFEDEEF1),
    surfaceVariant = Color(0xFF24272E),
    onSurfaceVariant = Color(0xFFA0A3AD),
    surfaceContainerLowest = Color(0xFF0C0D10),
    surfaceContainerLow = Color(0xFF15171B),
    surfaceContainer = Color(0xFF15171B),
    surfaceContainerHigh = Color(0xFF22252B),
    surfaceContainerHighest = Color(0xFF2A2D34),
    outline = Color(0xFF3A3D45),
    outlineVariant = Color(0xFF2A2D34),
    error = AppColors.Error,
    onError = Color.White,
)

private val LightScheme = lightColorScheme(
    primary = Color(0xFF4D6BF0),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDDE3FF),
    onPrimaryContainer = Color(0xFF14204F),
    secondaryContainer = Color(0xFFE2E7FF),
    onSecondaryContainer = Color(0xFF1B2550),
    background = Color(0xFFF4F5F8),
    onBackground = Color(0xFF15171B),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF15171B),
    surfaceVariant = Color(0xFFECEEF2),
    onSurfaceVariant = Color(0xFF5E626C),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF9FAFC),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFFFFFFF),
    surfaceContainerHighest = Color(0xFFF0F1F4),
    outline = Color(0xFFCDD0D6),
    outlineVariant = Color(0xFFE3E5EA),
    error = Color(0xFFE5484D),
    onError = Color.White,
)

private val AppTypography = Typography().let {
    it.copy(
        headlineSmall = it.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
        titleLarge = it.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = it.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    )
}

@Composable
fun MediaOrganizerTheme(darkTheme: Boolean, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkScheme else LightScheme,
        typography = AppTypography,
        content = content,
    )
}
