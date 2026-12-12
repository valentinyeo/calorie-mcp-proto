package ai.hypertask.calorie.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

private val variantAColors =
    lightColorScheme(
        primary = Accent,
        onPrimary = CardSurface,
        primaryContainer = AccentSoft,
        onPrimaryContainer = Accent,
        secondary = Ink,
        onSecondary = CardSurface,
        background = Canvas,
        onBackground = Ink,
        surface = CardSurface,
        onSurface = Ink,
        surfaceVariant = Canvas,
        onSurfaceVariant = InkMuted,
        surfaceContainerLow = Canvas,
        surfaceContainer = CardSurface,
        surfaceContainerHigh = CardSurface,
        outline = Hairline,
        outlineVariant = Hairline,
        error = Danger,
        onError = CardSurface,
        errorContainer = DangerSoft,
        onErrorContainer = Danger,
    )

/** Variant A: Day Strip and Ledger. One light theme; the palette is the brand. */
@Composable
fun CalorieTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = variantAColors, typography = CalorieTypography, content = content)
}
