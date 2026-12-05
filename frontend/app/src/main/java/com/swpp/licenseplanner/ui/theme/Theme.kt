package com.swpp.licenseplanner.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

private val LightColors = lightColorScheme(
    primary = UiColors.Action,
    onPrimary = Paper,
    secondary = UiColors.Action,
    onSecondary = Paper,
    background = Paper,
    onBackground = Ink,
    surface = Paper,
    onSurface = Ink,
    surfaceVariant = MutedSurface,
    onSurfaceVariant = InkSecondary,
    surfaceContainer = Paper,
    surfaceContainerHigh = Paper,
    surfaceContainerHighest = MutedSurface,
    outline = Outline,
    outlineVariant = Divider,
    error = UiColors.Error,
    onError = Paper,
)

@Composable
fun LicensePlannerTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = LightColors,
        typography = AppTypography,
        shapes = AppShapes,
        content = content,
    )
}
