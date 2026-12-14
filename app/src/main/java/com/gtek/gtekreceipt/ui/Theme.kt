package com.gtek.gtekreceipt.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Brand colours, taken from the app icon. */
object Brand {
    val Green = Color(0xFF12A16B)
    val Blue = Color(0xFF1257B8)
    val Yellow = Color(0xFFFFC83D)
    val Navy = Color(0xFF0D2B52)
    val Mint = Color(0xFF2FD39A)
    val Sky = Color(0xFF6EA8FF)
    val Danger = Color(0xFFFF6B6B)

    val gradient = Brush.linearGradient(listOf(Green, Blue))

    /** Colours a ledger can have. */
    val ledgerColors = listOf(
        0xFF2FD39A, 0xFF6EA8FF, 0xFFFFC83D, 0xFFFF8A65,
        0xFFB388FF, 0xFFFF6B9A, 0xFF4DD0E1, 0xFFAED581,
    ).map { it.toInt() }
}

private val Dark = darkColorScheme(
    primary = Brand.Mint,
    onPrimary = Color(0xFF00281A),
    primaryContainer = Color(0xFF0E5A3E),
    onPrimaryContainer = Color(0xFFB6F5D9),
    secondary = Brand.Sky,
    onSecondary = Color(0xFF002E6B),
    secondaryContainer = Color(0xFF173E7A),
    onSecondaryContainer = Color(0xFFD6E3FF),
    tertiary = Brand.Yellow,
    onTertiary = Color(0xFF3A2A00),
    tertiaryContainer = Color(0xFF4D3A00),
    onTertiaryContainer = Color(0xFFFFE08A),
    background = Color(0xFF070D18),
    onBackground = Color(0xFFE6EDF7),
    surface = Color(0xFF0B1322),
    onSurface = Color(0xFFE6EDF7),
    surfaceVariant = Color(0xFF1C2A45),
    onSurfaceVariant = Color(0xFF9AA8BD),
    surfaceContainerLowest = Color(0xFF060B15),
    surfaceContainerLow = Color(0xFF0E1728),
    surfaceContainer = Color(0xFF111B2E),
    surfaceContainerHigh = Color(0xFF16223A),
    surfaceContainerHighest = Color(0xFF1C2A45),
    outline = Color(0xFF2E3F5E),
    outlineVariant = Color(0xFF1E2B43),
    error = Brand.Danger,
    onError = Color(0xFF3B0000),
    errorContainer = Color(0xFF5C1616),
    onErrorContainer = Color(0xFFFFDAD6),
    scrim = Color(0xCC000000),
)

private val base = Typography()
private val AppTypography = base.copy(
    displaySmall = base.displaySmall.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
    headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.25).sp),
    headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
    titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold),
    titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    labelLarge = base.labelLarge.copy(fontWeight = FontWeight.SemiBold),
)

/** Numbers that line up in columns. */
val MoneyStyle = TextStyle(fontFeatureSettings = "tnum", fontWeight = FontWeight.SemiBold)

@Composable
fun GTekTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = Dark,
        typography = AppTypography,
        shapes = Shapes(
            small = RoundedCornerShape(10.dp),
            medium = RoundedCornerShape(16.dp),
            large = RoundedCornerShape(24.dp),
            extraLarge = RoundedCornerShape(28.dp),
        ),
        content = content,
    )
}
