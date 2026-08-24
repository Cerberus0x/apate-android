package com.apate.android.ui

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.apate.android.ui.theme.ApateColors
import com.apate.android.R
import com.apate.android.ui.theme.ApateTypography
import kotlinx.coroutines.launch

private const val SplashExitDurationMillis = 220

private val CerberusSignatureStyle = androidx.compose.ui.text.TextStyle(
    fontFamily = ApateTypography.cerberusSignature,
    fontWeight = FontWeight.Normal,
    fontSize = 15.sp,
    lineHeight = 20.sp,
    letterSpacing = 1.1.sp,
)

/** One-shot branding layer shown after the platform splash screen. */
@Composable
fun ApateSplashScreen(onFinished: () -> Unit) {
    val context = LocalContext.current
    val animationsEnabled = remember(context) {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
    }
    val containerAlpha = remember { Animatable(1f) }
    val glowStrength = remember { Animatable(if (animationsEnabled) 0.18f else 0.72f) }
    val iconAlpha = remember { Animatable(if (animationsEnabled) 0f else 1f) }
    val iconScale = remember { Animatable(if (animationsEnabled) 0.86f else 1f) }
    val iconOffsetY = remember { Animatable(if (animationsEnabled) 18f else 0f) }
    val titleAlpha = remember { Animatable(if (animationsEnabled) 0f else 1f) }
    val titleOffsetY = remember { Animatable(if (animationsEnabled) 10f else 0f) }
    val titleLetterSpacing = remember { Animatable(if (animationsEnabled) 4f else -2.34f) }
    val signatureAlpha = remember { Animatable(if (animationsEnabled) 0f else 1f) }
    val signatureOffsetX = remember { Animatable(if (animationsEnabled) -18f else 0f) }

    LaunchedEffect(Unit) {
        if (!animationsEnabled) {
            kotlinx.coroutines.delay(120L)
            onFinished()
            return@LaunchedEffect
        }
        kotlinx.coroutines.coroutineScope {
            launch {
                glowStrength.animateTo(0.82f, tween(520))
                glowStrength.animateTo(0.62f, tween(360))
            }
            launch {
                iconAlpha.animateTo(1f, tween(240))
            }
            launch {
                iconScale.animateTo(1.04f, tween(360))
                iconScale.animateTo(1f, tween(180))
            }
            launch {
                iconOffsetY.animateTo(0f, tween(420))
            }
            launch {
                kotlinx.coroutines.delay(360L)
                titleAlpha.animateTo(1f, tween(260))
            }
            launch {
                kotlinx.coroutines.delay(360L)
                titleOffsetY.animateTo(0f, tween(300))
            }
            launch {
                kotlinx.coroutines.delay(360L)
                titleLetterSpacing.animateTo(-2.34f, tween(360))
            }
            launch {
                kotlinx.coroutines.delay(680L)
                signatureAlpha.animateTo(1f, tween(260))
            }
            launch {
                kotlinx.coroutines.delay(680L)
                signatureOffsetX.animateTo(0f, tween(320))
            }
        }
        kotlinx.coroutines.delay(260L)
        containerAlpha.animateTo(
            targetValue = 0f,
            animationSpec = tween(durationMillis = SplashExitDurationMillis),
        )
        onFinished()
    }

    ApateBrandingContent(
        modifier = Modifier.graphicsLayer { alpha = containerAlpha.value },
        glowStrength = glowStrength.value,
        titleLetterSpacingSp = titleLetterSpacing.value,
        iconModifier = Modifier.graphicsLayer {
            alpha = iconAlpha.value
            scaleX = iconScale.value
            scaleY = iconScale.value
            translationY = iconOffsetY.value.dp.toPx()
        },
        titleModifier = Modifier.graphicsLayer {
            alpha = titleAlpha.value
            translationY = titleOffsetY.value.dp.toPx()
        },
        signatureModifier = Modifier.graphicsLayer {
            alpha = signatureAlpha.value
            translationX = signatureOffsetX.value.dp.toPx()
        },
    )
}

/** Pure display layer shared by the splash and its screenshot/test surface. */
@Composable
fun ApateBrandingContent(
    modifier: Modifier = Modifier,
    glowStrength: Float = 0.64f,
    titleLetterSpacingSp: Float = -2.34f,
    iconModifier: Modifier = Modifier,
    titleModifier: Modifier = Modifier,
    signatureModifier: Modifier = Modifier,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(ApateColors.Background, ApateColors.DeepBackground, ApateColors.Background),
                ),
            ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind {
                    drawRect(
                        brush = Brush.radialGradient(
                            colors = listOf(ApateColors.Ambient.copy(alpha = glowStrength.coerceIn(0f, 1f)), Color.Transparent),
                            radius = 700f,
                        ),
                    )
                },
        )
        Column(
            modifier = modifier
                .align(Alignment.Center)
                .fillMaxWidth()
                .widthIn(max = 360.dp)
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Image(
                painter = painterResource(R.drawable.apate_icon_foreground),
                contentDescription = "Apate icon",
                modifier = iconModifier
                    .size(144.dp)
                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(22.dp)),
            )
            androidx.compose.material3.Text(
                text = "Apate",
                style = ApateTypography.brand.copy(
                    fontSize = 48.sp,
                    lineHeight = 52.sp,
                    letterSpacing = titleLetterSpacingSp.sp,
                ),
                color = ApateColors.TextPrimary,
                modifier = titleModifier,
            )
            CerberusSignature(modifier = signatureModifier, color = ApateColors.TextSecondary)
        }
    }
}

/** Low-emphasis signature used at the end of the scrollable app content. */
@Composable
fun CerberusSignature(
    modifier: Modifier = Modifier,
    color: Color = ApateColors.TextMuted,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .testTag("apate_cerberus_signature")
            .semantics { contentDescription = "Built by Cerberus" },
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.material3.Text(
            text = "BUILT BY CERBERUS",
            style = CerberusSignatureStyle,
            color = color,
        )
    }
}
