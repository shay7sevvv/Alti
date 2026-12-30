package com.alti.android.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

private val AltiDarkColorScheme = darkColorScheme(
    primary = AltiDarkPrimary,
    onPrimary = AltiDarkOnPrimary,
    primaryContainer = AltiDarkPrimaryContainer,
    onPrimaryContainer = AltiDarkOnPrimaryContainer,
    secondary = AltiDarkSecondary,
    onSecondary = AltiDarkOnSecondary,
    secondaryContainer = AltiDarkSecondaryContainer,
    onSecondaryContainer = AltiDarkOnSecondaryContainer,
    tertiary = AltiDarkTertiary,
    onTertiary = AltiDarkOnTertiary,
    tertiaryContainer = AltiDarkTertiaryContainer,
    onTertiaryContainer = AltiDarkOnTertiaryContainer,
    background = AltiDarkBackground,
    onBackground = AltiDarkOnBackground,
    surface = AltiDarkSurface,
    onSurface = AltiDarkOnSurface,
    surfaceVariant = AltiDarkSurfaceVariant,
    onSurfaceVariant = AltiDarkOnSurfaceVariant,
    outline = AltiDarkOutline,
    outlineVariant = AltiDarkOutlineVariant,
    surfaceContainerLowest = AltiDarkSurfaceContainerLowest,
    surfaceContainerLow = AltiDarkSurfaceContainerLow,
    surfaceContainer = AltiDarkSurfaceContainer,
    surfaceContainerHigh = AltiDarkSurfaceContainerHigh,
    surfaceContainerHighest = AltiDarkSurfaceContainerHighest
)

private val AltiLightColorScheme = lightColorScheme(
    primary = AltiLightPrimary,
    onPrimary = AltiLightOnPrimary,
    primaryContainer = AltiLightPrimaryContainer,
    onPrimaryContainer = AltiLightOnPrimaryContainer,
    secondary = AltiLightSecondary,
    onSecondary = AltiLightOnSecondary,
    secondaryContainer = AltiLightSecondaryContainer,
    onSecondaryContainer = AltiLightOnSecondaryContainer,
    tertiary = AltiLightTertiary,
    onTertiary = AltiLightOnTertiary,
    tertiaryContainer = AltiLightTertiaryContainer,
    onTertiaryContainer = AltiLightOnTertiaryContainer,
    background = AltiLightBackground,
    onBackground = AltiLightOnBackground,
    surface = AltiLightSurface,
    onSurface = AltiLightOnSurface,
    surfaceVariant = AltiLightSurfaceVariant,
    onSurfaceVariant = AltiLightOnSurfaceVariant,
    outline = AltiLightOutline,
    outlineVariant = AltiLightOutlineVariant,
    surfaceContainerLowest = AltiLightSurfaceContainerLowest,
    surfaceContainerLow = AltiLightSurfaceContainerLow,
    surfaceContainer = AltiLightSurfaceContainer,
    surfaceContainerHigh = AltiLightSurfaceContainerHigh,
    surfaceContainerHighest = AltiLightSurfaceContainerHighest
)

/**
 * Material 3 主题：
 * - Android 12+ 自动启用 Material You 动态取色 (Dynamic Color)
 * - 自动跟随系统浅色 / 深色模式，使用标准 Tonal Surface 层级
 */
@Composable
fun AltiTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> AltiDarkColorScheme
        else -> AltiLightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = AltiTypography,
        content = content
    )
}
