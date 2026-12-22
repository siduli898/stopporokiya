package com.example.ui.theme

import android.app.Activity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

private val NirapodLightColorScheme = lightColorScheme(
    primary = SagePrimary,
    onPrimary = SageOnPrimary,
    primaryContainer = SagePrimaryContainer,
    onPrimaryContainer = SageOnPrimaryContainer,
    secondary = EucalyptusSecondary,
    onSecondary = EucalyptusOnSecondary,
    secondaryContainer = LichenSecondaryContainer,
    onSecondaryContainer = LichenOnSecondaryContainer,
    tertiary = OchreTertiary,
    onTertiary = OchreOnTertiary,
    tertiaryContainer = OchreTertiaryContainer,
    onTertiaryContainer = OchreOnTertiaryContainer,
    error = TerracottaError,
    onError = TerracottaOnError,
    errorContainer = TerracottaErrorContainer,
    onErrorContainer = TerracottaOnErrorContainer,
    background = AlabasterBackground,
    onBackground = PineInkOnBackground,
    surface = LinenSurface,
    onSurface = PineInkOnBackground,
    surfaceVariant = SurfaceContainerLow,
    onSurfaceVariant = MutedMossOnSurfaceVariant,
    surfaceContainerLowest = SurfaceContainerLowest,
    surfaceContainerLow = SurfaceContainerLow,
    surfaceContainer = SurfaceContainer,
    surfaceContainerHigh = SurfaceContainerHigh,
    surfaceContainerHighest = SurfaceContainerHighest,
    outline = StoneOutline,
    outlineVariant = StoneOutlineVariant,
)

private val NirapodDarkColorScheme = darkColorScheme(
    primary = DarkPrimary,
    onPrimary = DarkOnPrimary,
    primaryContainer = DarkPrimaryContainer,
    onPrimaryContainer = DarkOnPrimaryContainer,
    secondary = EucalyptusSecondary,
    onSecondary = EucalyptusOnSecondary,
    secondaryContainer = DarkSurfaceHigh,
    onSecondaryContainer = AlabasterBackground,
    tertiary = OchreTertiaryContainer,
    onTertiary = OchreOnTertiaryContainer,
    tertiaryContainer = Color(0xFF423015),
    onTertiaryContainer = OchreTertiaryContainer,
    error = Color(0xFFE58C82),
    onError = Color(0xFF421511),
    errorContainer = Color(0xFF5A251F),
    onErrorContainer = TerracottaErrorContainer,
    background = DarkBackground,
    onBackground = AlabasterBackground,
    surface = DarkSurface,
    onSurface = AlabasterBackground,
    surfaceVariant = DarkSurfaceContainer,
    onSurfaceVariant = DarkOnSurfaceVariant,
    surfaceContainerLowest = DarkSurfaceLowest,
    surfaceContainerLow = DarkSurfaceLow,
    surfaceContainer = DarkSurfaceContainer,
    surfaceContainerHigh = DarkSurfaceHigh,
    surfaceContainerHighest = DarkSurfaceHighest,
    outline = DarkOutline,
    outlineVariant = DarkOutlineVariant,
)

/**
 * Paints a soft warm alabaster canvas with subtle top-left sage light
 * and bottom-right warm sand depth so screens never feel flat or sterile.
 */
@Composable
fun Modifier.ambientSageBackdrop(): Modifier {
    val base = MaterialTheme.colorScheme.background
    val sageGlow = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)
    val sandGlow = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.34f)
    return this.drawBehind {
        drawRect(color = base)
        val radiusTop = size.maxDimension * 0.72f
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(sageGlow, Color.Transparent),
                center = Offset(size.width * 0.08f, size.height * 0.02f),
                radius = radiusTop,
            ),
            radius = radiusTop,
            center = Offset(size.width * 0.08f, size.height * 0.02f),
        )
        val radiusBottom = size.maxDimension * 0.65f
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(sandGlow, Color.Transparent),
                center = Offset(size.width * 0.96f, size.height * 0.88f),
                radius = radiusBottom,
            ),
            radius = radiusBottom,
            center = Offset(size.width * 0.96f, size.height * 0.88f),
        )
    }
}

@Composable
fun NirapodTheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) NirapodDarkColorScheme else NirapodLightColorScheme
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = NirapodTypography,
        shapes = NirapodShapes,
        content = content,
    )
}
