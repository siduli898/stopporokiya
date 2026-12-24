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

// Harmonized Soft Ceramic Light + Muted Slate Blue Glass (matches Astha Parent)
val SagePrimary = Color(0xFF3D5A73)
val SagePrimaryContainer = Color(0xFFE3EBF3)
val SageOnPrimaryContainer = Color(0xFF192B3D)
val AlabasterBg = Color(0xFFF3F5F8)
val PineInk = Color(0xFF1B2733)
val SurfaceLow = Color(0xFFEFF2F6)
val SurfaceMid = Color(0xFFE7ECF2)
val SurfaceHigh = Color(0xFFDDE4EC)
val SurfaceHighest = Color(0xFFD2DBE6)
val MutedMoss = Color(0xFF586777)
val StoneBorder = Color(0xFFD8E0E9)
val OchreAccent = Color(0xFF9E6E32)
val OchreContainer = Color(0xFFF7EFE1)
val TerracottaError = Color(0xFFA94A4A)
val TerracottaContainer = Color(0xFFF9EAEA)
val OnlineGreen = Color(0xFF2F7D62)

private val ChildLightColorScheme = lightColorScheme(
    primary = SagePrimary,
    onPrimary = Color(0xFFFCFDFF),
    primaryContainer = SagePrimaryContainer,
    onPrimaryContainer = SageOnPrimaryContainer,
    secondary = Color(0xFF5E7184),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFEAEFF4),
    onSecondaryContainer = Color(0xFF1F2D3B),
    tertiary = OchreAccent,
    onTertiary = Color.White,
    tertiaryContainer = OchreContainer,
    onTertiaryContainer = Color(0xFF3E2709),
    error = TerracottaError,
    onError = Color.White,
    errorContainer = TerracottaContainer,
    onErrorContainer = Color(0xFF471616),
    background = AlabasterBg,
    onBackground = PineInk,
    surface = Color(0xFAFFFFFF),
    onSurface = PineInk,
    surfaceVariant = SurfaceLow,
    onSurfaceVariant = MutedMoss,
    surfaceContainerLowest = Color(0xF5FFFFFF),
    surfaceContainerLow = SurfaceLow,
    surfaceContainer = SurfaceMid,
    surfaceContainerHigh = SurfaceHigh,
    surfaceContainerHighest = SurfaceHighest,
    outline = Color(0xFF8191A2),
    outlineVariant = StoneBorder,
)

private val ChildDarkColorScheme = darkColorScheme(
    primary = Color(0xFFA6C4DF),
    onPrimary = Color(0xFF11283B),
    primaryContainer = Color(0xFF233B50),
    onPrimaryContainer = SagePrimaryContainer,
    secondary = Color(0xFF5E7184),
    onSecondary = Color.White,
    tertiary = OchreContainer,
    onTertiary = Color(0xFF3E2709),
    tertiaryContainer = Color(0xFF423015),
    onTertiaryContainer = OchreContainer,
    error = Color(0xFFE58C8C),
    onError = Color(0xFF471616),
    errorContainer = Color(0xFF5A2525),
    onErrorContainer = TerracottaContainer,
    background = Color(0xFF11161C),
    onBackground = AlabasterBg,
    surface = Color(0xFF171E26),
    onSurface = AlabasterBg,
    surfaceVariant = Color(0xFF1E2731),
    onSurfaceVariant = Color(0xFFAAB8C7),
    surfaceContainerLowest = Color(0xFF0E1318),
    surfaceContainerLow = Color(0xFF171E26),
    surfaceContainer = Color(0xFF1E2731),
    surfaceContainerHigh = Color(0xFF25303C),
    surfaceContainerHighest = Color(0xFF2E3B49),
    outline = Color(0xFF607183),
    outlineVariant = Color(0xFF2D3A47),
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

/**
 * Porcelain ceramic ambient backdrop with subtle pearl-blue and warm-ivory glass light washes.
 */
@Composable
fun Modifier.ambientChildBackdrop(): Modifier {
    val base = MaterialTheme.colorScheme.background
    val iceGlow = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.62f)
    val warmGlow = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.42f)
    return this.drawBehind {
        drawRect(color = base)
        val radiusTop = size.maxDimension * 0.76f
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(iceGlow, Color.Transparent),
                center = Offset(size.width * 0.12f, size.height * 0.03f),
                radius = radiusTop,
            ),
            radius = radiusTop,
            center = Offset(size.width * 0.12f, size.height * 0.03f),
        )
        val radiusBottom = size.maxDimension * 0.66f
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(warmGlow, Color.Transparent),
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
