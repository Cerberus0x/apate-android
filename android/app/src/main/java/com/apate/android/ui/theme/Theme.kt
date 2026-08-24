package com.apate.android.ui.theme

import android.app.Activity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.apate.android.R

/** Candidate C's fixed dark palette. Keep these values independent from system theme. */
object ApateColors {
    val Background = Color(0xFF02040D)
    val DeepBackground = Color(0xFF030817)
    val Ambient = Color(0xFF07144D)

    val Panel = Color(0xD107102A)
    val PanelStrong = Color(0xF5060C20)
    val Control = Color(0xB8050A1B)

    val Primary = Color(0xFF2366FF)
    val Bright = Color(0xFF3F7CFF)
    val DeepAction = Color(0xFF1738D7)
    val DisabledActionStart = Color(0xFF20283A)
    val DisabledAction = Color(0xFF2B3549)
    val DisabledActionEnd = Color(0xFF374257)

    val TextPrimary = Color(0xFFF8FAFF)
    val TextSecondary = Color(0xFFB9C0D2)
    val TextMuted = Color(0xFF77819A)
    val TextAccent = Color(0xFF7EABFF)

    val BorderSubtle = Color(0x337B98E7)
    val BorderAccent = Color(0x944771FF)

    val Success = Color(0xFF1884A9)
    val Error = Color(0xFFFF5267)
}

object ApateSpacing {
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 20.dp
    val xxl = 24.dp
    val section = 28.dp
    val screen = 32.dp
}

object ApateShapes {
    val control = androidx.compose.foundation.shape.RoundedCornerShape(20.dp)
    val panel = androidx.compose.foundation.shape.RoundedCornerShape(28.dp)
    val pill = androidx.compose.foundation.shape.RoundedCornerShape(percent = 50)
}

private val Outfit = FontFamily(
    Font(R.font.outfit_bold, FontWeight.Bold),
)

/** Embedded Space Mono face used only for the Cerberus signature. */
private val CerberusSignature = FontFamily(
    Font(R.font.space_mono_regular, FontWeight.Normal),
)

private val Inter = FontFamily(
    Font(R.font.inter_thin, FontWeight.Thin),
)

private val NotoSansSc = FontFamily(
    Font(R.font.noto_sans_sc_light, FontWeight.Light),
)

/** Named styles map the design tokens to real variable-font weights. */
object ApateTypography {
    val cerberusSignature = CerberusSignature
    val brand = TextStyle(
        fontFamily = Outfit,
        fontWeight = FontWeight.Bold,
        fontSize = 52.sp,
        lineHeight = 45.sp,
        letterSpacing = (-2.34).sp,
    )
    val fileTitle = TextStyle(
        fontFamily = Inter,
        fontWeight = FontWeight.Thin,
        fontSize = 28.sp,
        lineHeight = 31.sp,
        letterSpacing = (-0.56).sp,
    )
    val chineseHeading = TextStyle(
        fontFamily = NotoSansSc,
        fontWeight = FontWeight.Light,
        fontSize = 21.sp,
        lineHeight = 27.sp,
        letterSpacing = 0.21.sp,
    )
    val chineseBody = TextStyle(
        fontFamily = NotoSansSc,
        fontWeight = FontWeight.Light,
        fontSize = 13.sp,
        lineHeight = 19.5.sp,
    )
    val primaryAction = TextStyle(
        fontFamily = NotoSansSc,
        fontWeight = FontWeight.Light,
        fontSize = 21.sp,
        lineHeight = 21.sp,
        letterSpacing = 0.42.sp,
    )
    val latinLabel = TextStyle(
        fontFamily = Inter,
        fontWeight = FontWeight.Thin,
        fontSize = 14.sp,
        lineHeight = 17.sp,
    )

    internal fun materialTypography(): Typography = Typography(
        displayLarge = brand,
        headlineMedium = fileTitle,
        titleLarge = chineseHeading,
        titleMedium = chineseHeading.copy(fontSize = 17.sp, lineHeight = 23.sp),
        bodyLarge = chineseBody.copy(fontSize = 14.sp, lineHeight = 21.sp),
        bodyMedium = chineseBody,
        bodySmall = chineseBody.copy(fontSize = 12.sp, lineHeight = 18.sp),
        labelLarge = primaryAction.copy(fontSize = 16.sp, lineHeight = 20.sp),
        labelMedium = latinLabel,
        labelSmall = latinLabel.copy(fontSize = 12.sp, lineHeight = 15.sp),
    )
}

private val CandidateDarkColors = darkColorScheme(
    primary = ApateColors.Primary,
    onPrimary = ApateColors.TextPrimary,
    primaryContainer = ApateColors.DeepAction,
    onPrimaryContainer = ApateColors.TextPrimary,
    secondary = ApateColors.Bright,
    onSecondary = ApateColors.TextPrimary,
    secondaryContainer = ApateColors.Control,
    onSecondaryContainer = ApateColors.TextSecondary,
    tertiary = ApateColors.TextAccent,
    onTertiary = ApateColors.Background,
    tertiaryContainer = ApateColors.Control,
    onTertiaryContainer = ApateColors.TextSecondary,
    background = ApateColors.Background,
    onBackground = ApateColors.TextPrimary,
    surface = ApateColors.PanelStrong,
    onSurface = ApateColors.TextPrimary,
    surfaceVariant = ApateColors.Control,
    onSurfaceVariant = ApateColors.TextSecondary,
    outline = ApateColors.BorderSubtle,
    outlineVariant = ApateColors.BorderSubtle,
    error = ApateColors.Error,
    onError = ApateColors.TextPrimary,
    errorContainer = Color(0x662A0D1A),
    onErrorContainer = ApateColors.TextPrimary,
)

@Composable
@Suppress("DEPRECATION")
fun ApateTheme(content: @Composable () -> Unit) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            (view.context as? Activity)?.window?.let { window ->
                window.statusBarColor = ApateColors.Background.toArgbCompat()
                window.navigationBarColor = ApateColors.Background.toArgbCompat()
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = false
                    isAppearanceLightNavigationBars = false
                }
            }
        }
    }
    MaterialTheme(
        colorScheme = CandidateDarkColors,
        typography = ApateTypography.materialTypography(),
        content = content,
    )
}

private fun Color.toArgbCompat(): Int =
    android.graphics.Color.argb(
        (alpha * 255f).toInt(),
        (red * 255f).toInt(),
        (green * 255f).toInt(),
        (blue * 255f).toInt(),
    )
