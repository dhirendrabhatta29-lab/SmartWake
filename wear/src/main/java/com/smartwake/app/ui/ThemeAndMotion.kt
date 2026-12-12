package com.smartwake.app.ui

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import java.util.Locale

object SmartWakePalette {
    val PureBlack = Color(0xFF000000)
    val DeepNight = Color(0xFF0A1420)

    val SurfaceSoft = Color(0x18FFFFFF)
    val SurfaceElevated = Color(0x22FFFFFF)
    val HairlineTop = Color(0x36FFFFFF)
    val HairlineBottom = Color(0x0AFFFFFF)

    val AuroraTeal = Color(0xFF5EEAD4)
    val AuroraCyan = Color(0xFF38BDF8)
    val DawnAmber = Color(0xFFFCD34D)
    val DawnWarm = Color(0xFFF59E0B)
    val LavenderSoft = Color(0xFFC4B5FD)

    val TextPrimary = Color(0xFFF8FAFC)
    val TextSecondary = Color(0xFF94A3B8)
    val TextMuted = Color(0xFF64748B)
    val TextOnAccent = Color(0xFF031719)
}

data class FormattedTime(
    val hourText: String,
    val minuteText: String,
    val period: String?
)

fun formatTimeForDevice(context: Context, hour24: Int, minute: Int): FormattedTime {
    val is24h = DateFormat.is24HourFormat(context)
    val minStr = String.format(Locale.getDefault(), "%02d", minute)
    return if (is24h) {
        FormattedTime(
            hourText = String.format(Locale.getDefault(), "%02d", hour24),
            minuteText = minStr,
            period = null
        )
    } else {
        val h12 = when {
            hour24 == 0 -> 12
            hour24 > 12 -> hour24 - 12
            else -> hour24
        }
        val period = if (hour24 < 12) "AM" else "PM"
        FormattedTime(
            hourText = String.format(Locale.getDefault(), "%02d", h12),
            minuteText = minStr,
            period = period
        )
    }
}

fun formatShortTime(context: Context, hour24: Int, minute: Int): String {
    val ft = formatTimeForDevice(context, hour24, minute)
    return if (ft.period != null) {
        "${ft.hourText.trimStart('0').ifEmpty { "12" }}:${ft.minuteText}"
    } else {
        "${ft.hourText}:${ft.minuteText}"
    }
}

fun Modifier.fluidPress(
    onClick: () -> Unit,
    pressedScale: Float = 0.90f
): Modifier = composed {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val haptic = LocalHapticFeedback.current
    val scale by animateFloatAsState(
        targetValue = if (isPressed) pressedScale else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "fluidPressScale"
    )
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .clickable(
            interactionSource = interactionSource,
            indication = null
        ) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onClick()
        }
}

@Composable
fun GlassSurfaceBox(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(22.dp),
    accentColor: Color? = null,
    filledAccent: Boolean = false,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val fillBrush = when {
        filledAccent && accentColor != null -> Brush.verticalGradient(
            listOf(accentColor, accentColor.copy(alpha = 0.82f))
        )
        accentColor != null -> Brush.verticalGradient(
            listOf(accentColor.copy(alpha = 0.20f), accentColor.copy(alpha = 0.08f))
        )
        else -> Brush.verticalGradient(
            listOf(SmartWakePalette.SurfaceElevated, SmartWakePalette.SurfaceSoft)
        )
    }

    val borderBrush = when {
        filledAccent && accentColor != null -> Brush.verticalGradient(
            listOf(Color.White.copy(alpha = 0.45f), Color.Transparent)
        )
        accentColor != null -> Brush.verticalGradient(
            listOf(accentColor.copy(alpha = 0.48f), accentColor.copy(alpha = 0.08f))
        )
        else -> Brush.verticalGradient(
            listOf(SmartWakePalette.HairlineTop, SmartWakePalette.HairlineBottom)
        )
    }

    val base = modifier
        .clip(shape)
        .background(fillBrush, shape)
        .border(0.75.dp, borderBrush, shape)

    val finalMod = if (onClick != null) base.fluidPress(onClick = onClick) else base

    Box(
        modifier = finalMod,
        contentAlignment = Alignment.Center,
        content = content
    )
}

@Composable
fun GlassCircleButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    accentColor: Color? = null,
    filledAccent: Boolean = false,
    content: @Composable BoxScope.() -> Unit
) {
    GlassSurfaceBox(
        modifier = modifier,
        shape = CircleShape,
        accentColor = accentColor,
        filledAccent = filledAccent,
        onClick = onClick,
        content = content
    )
}
