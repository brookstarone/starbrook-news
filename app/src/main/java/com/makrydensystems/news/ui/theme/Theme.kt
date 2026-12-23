package com.makrydensystems.news.ui.theme

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider

/**
 * Every Material slot is mapped (Build 51). Slots left unset fall back
 * to the framework's purple-grey defaults, which is how dialogs,
 * menus, switches and fields on screens that use stock components
 * (Weather, Portal, Saved) quietly drifted off-brand. Mapping the
 * whole scheme makes stock components uniform by construction, even
 * on screens this pass does not own.
 */
private fun starBrookColorScheme(colors: StarBrookPalette) = darkColorScheme(
    primary = colors.gold,
    onPrimary = colors.onGold,
    primaryContainer = colors.goldsoft,
    onPrimaryContainer = colors.gold,
    inversePrimary = colors.golddark,
    secondary = colors.accentPurple,
    onSecondary = colors.textPrimary,
    secondaryContainer = colors.surfaceVariant,
    onSecondaryContainer = colors.textPrimary,
    tertiary = colors.liveRed,
    onTertiary = colors.textPrimary,
    tertiaryContainer = colors.reddeep,
    onTertiaryContainer = colors.redsoft,
    background = colors.background,
    onBackground = colors.textPrimary,
    surface = colors.surface,
    onSurface = colors.textPrimary,
    surfaceVariant = colors.surfaceVariant,
    onSurfaceVariant = colors.textSecondary,
    surfaceTint = colors.background,
    inverseSurface = colors.textPrimary,
    inverseOnSurface = colors.background,
    error = colors.liveRed,
    onError = colors.textPrimary,
    errorContainer = colors.reddeep,
    onErrorContainer = colors.redsoft,
    outline = colors.border,
    outlineVariant = colors.border,
    scrim = colors.background,
    surfaceBright = colors.surface,
    surfaceDim = colors.background,
    surfaceContainer = colors.surface,
    surfaceContainerHigh = colors.surface,
    surfaceContainerHighest = colors.goldsoft,
    surfaceContainerLow = colors.surfaceVariant,
    surfaceContainerLowest = colors.background,
)

private fun starBrookTypography() = Typography(
    displayLarge = StarBrookType.display,
    displayMedium = StarBrookType.pageTitle,
    displaySmall = StarBrookType.headline,
    headlineLarge = StarBrookType.headline,
    headlineMedium = StarBrookType.sectionTitle,
    headlineSmall = StarBrookType.title,
    titleLarge = StarBrookType.title,
    titleMedium = StarBrookType.titleSmall,
    titleSmall = StarBrookType.label,
    bodyLarge = StarBrookType.body,
    bodyMedium = StarBrookType.deck,
    bodySmall = StarBrookType.bodySmall,
    labelLarge = StarBrookType.label,
    labelMedium = StarBrookType.meta,
    labelSmall = StarBrookType.caption,
)

/**
 * StarBrook theme. Wraps MaterialTheme with the StarBrook palette,
 * type scale, and shapes, and exposes [StarBrookColors] as a
 * CompositionLocal for direct token access.
 *
 * Dark-first and dark-only: there is no light theme. Every screen
 * renders on [StarBrookColors.background]; nothing may assume a
 * light surface.
 */
@Composable
fun StarBrookTheme(content: @Composable () -> Unit) {
    val colors = DarkStarBrookColors
    CompositionLocalProvider(
        LocalStarBrookColors provides colors,
        // Bare Text() anywhere renders in the system body style and
        // primary color -- never the framework default.
        LocalTextStyle provides StarBrookType.body,
        LocalContentColor provides colors.textPrimary,
    ) {
        MaterialTheme(
            colorScheme = starBrookColorScheme(colors),
            typography = starBrookTypography(),
            shapes = StarBrookMaterialShapes,
            content = content,
        )
    }
}

/** Convenience access to the current palette as a plain value. */
val StarBrookPaletteCurrent: StarBrookPalette
    @Composable get() = LocalStarBrookColors.current
