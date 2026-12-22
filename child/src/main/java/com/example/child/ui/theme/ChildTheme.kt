package com.example.child.ui.theme

import android.app.Activity
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.example.child.R

// Harmonized Elevated Forest Sage palette (matches Parent app)
val SagePrimary = Color(0xFF32604D)
val SagePrimaryContainer = Color(0xFFD9EAE2)
val SageOnPrimaryContainer = Color(0xFF143024)
val AlabasterBg = Color(0xFFF6F7F2)
val PineInk = Color(0xFF19221D)
val SurfaceLow = Color(0xFFF1F3EC)
val SurfaceMid = Color(0xFFE9EDE4)
val SurfaceHigh = Color(0xFFDFE5D9)
val SurfaceHighest = Color(0xFFD5DDD0)
val MutedMoss = Color(0xFF526158)
val StoneBorder = Color(0xFFD2DACF)
val OchreAccent = Color(0xFF9E6B2E)
val OchreContainer = Color(0xFFF5E9D4)
val TerracottaError = Color(0xFFA8463B)
val TerracottaContainer = Color(0xFFF8E5E2)
val OnlineGreen = Color(0xFF2A7B56)

private val ChildLightColorScheme = lightColorScheme(
    primary = SagePrimary,
    onPrimary = Color(0xFFFBFDFB),
    primaryContainer = SagePrimaryContainer,
    onPrimaryContainer = SageOnPrimaryContainer,
    secondary = Color(0xFF557063),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE4ECE6),
    onSecondaryContainer = Color(0xFF1E3027),
    tertiary = OchreAccent,
    onTertiary = Color.White,
    tertiaryContainer = OchreContainer,
    onTertiaryContainer = Color(0xFF3B2407),
    error = TerracottaError,
    onError = Color.White,
    errorContainer = TerracottaContainer,
    onErrorContainer = Color(0xFF421511),
    background = AlabasterBg,
    onBackground = PineInk,
    surface = Color.White,
    onSurface = PineInk,
    surfaceVariant = SurfaceLow,
    onSurfaceVariant = MutedMoss,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = SurfaceLow,
    surfaceContainer = SurfaceMid,
    surfaceContainerHigh = SurfaceHigh,
    surfaceContainerHighest = SurfaceHighest,
    outline = Color(0xFF7D8C83),
    outlineVariant = StoneBorder,
)

private val ChildDarkColorScheme = darkColorScheme(
    primary = Color(0xFF9AC9B2),
    onPrimary = Color(0xFF0D281C),
    primaryContainer = Color(0xFF224234),
    onPrimaryContainer = SagePrimaryContainer,
    secondary = Color(0xFF557063),
    onSecondary = Color.White,
    tertiary = OchreContainer,
    onTertiary = Color(0xFF3B2407),
    tertiaryContainer = Color(0xFF423015),
    onTertiaryContainer = OchreContainer,
    error = Color(0xFFE58C82),
    onError = Color(0xFF421511),
    errorContainer = Color(0xFF5A251F),
    onErrorContainer = TerracottaContainer,
    background = Color(0xFF101613),
    onBackground = AlabasterBg,
    surface = Color(0xFF161F1B),
    onSurface = AlabasterBg,
    surfaceVariant = Color(0xFF1C2722),
    onSurfaceVariant = Color(0xFFAAB8B0),
    surfaceContainerLowest = Color(0xFF0C120F),
    surfaceContainerLow = Color(0xFF161F1B),
    surfaceContainer = Color(0xFF1C2722),
    surfaceContainerHigh = Color(0xFF23302A),
    surfaceContainerHighest = Color(0xFF2B3A33),
    outline = Color(0xFF5E6F66),
    outlineVariant = Color(0xFF2D3C34),
)

private val DisplayFont = FontFamily(
    Font(R.font.plus_jakarta_sans, FontWeight.Normal),
    Font(R.font.plus_jakarta_sans, FontWeight.SemiBold),
    Font(R.font.plus_jakarta_sans, FontWeight.Bold),
)

private val BodyFont = FontFamily(
    Font(R.font.dm_sans, FontWeight.Normal),
    Font(R.font.dm_sans, FontWeight.Medium),
    Font(R.font.dm_sans, FontWeight.SemiBold),
)

private val ChildTypography = Typography(
    headlineLarge = TextStyle(fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 34.sp, letterSpacing = (-0.4).sp),
    headlineMedium = TextStyle(fontFamily = DisplayFont, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 28.sp, letterSpacing = (-0.25).sp),
    titleLarge = TextStyle(fontFamily = DisplayFont, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, lineHeight = 24.sp, letterSpacing = (-0.1).sp),
    titleMedium = TextStyle(fontFamily = BodyFont, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp),
    titleSmall = TextStyle(fontFamily = BodyFont, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontFamily = BodyFont, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontFamily = BodyFont, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontFamily = BodyFont, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontFamily = BodyFont, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontFamily = BodyFont, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp),
)

val TabularStyle = TextStyle(fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum")

private val ChildShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun Modifier.ambientChildBackdrop(): Modifier {
    val base = MaterialTheme.colorScheme.background
    val sageGlow = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)
    val sandGlow = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.32f)
    return this.drawBehind {
        drawRect(color = base)
        val radiusTop = size.maxDimension * 0.72f
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(sageGlow, Color.Transparent),
                center = Offset(size.width * 0.1f, size.height * 0.04f),
                radius = radiusTop,
            ),
            radius = radiusTop,
            center = Offset(size.width * 0.1f, size.height * 0.04f),
        )
        val radiusBottom = size.maxDimension * 0.62f
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(sandGlow, Color.Transparent),
                center = Offset(size.width * 0.94f, size.height * 0.9f),
                radius = radiusBottom,
            ),
            radius = radiusBottom,
            center = Offset(size.width * 0.94f, size.height * 0.9f),
        )
    }
}

@Composable
fun NirapodChildTheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) ChildDarkColorScheme else ChildLightColorScheme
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
        typography = ChildTypography,
        shapes = ChildShapes,
        content = content,
    )
}
