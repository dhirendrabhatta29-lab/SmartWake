package com.smartwake.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
fun IconDawnBell(
    color: Color,
    modifier: Modifier = Modifier,
    size: Dp = 15.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = Stroke(width = w * 0.12f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val bell = Path().apply {
            moveTo(w * 0.22f, h * 0.68f)
            lineTo(w * 0.78f, h * 0.68f)
            lineTo(w * 0.72f, h * 0.43f)
            cubicTo(w * 0.72f, h * 0.23f, w * 0.28f, h * 0.23f, w * 0.28f, h * 0.43f)
            close()
        }
        drawPath(bell, color = color, style = stroke)
        drawLine(color, Offset(w * 0.41f, h * 0.83f), Offset(w * 0.59f, h * 0.83f), strokeWidth = w * 0.12f, cap = StrokeCap.Round)
        drawLine(color, Offset(w * 0.50f, h * 0.13f), Offset(w * 0.50f, h * 0.22f), strokeWidth = w * 0.11f, cap = StrokeCap.Round)
    }
}

@Composable
fun IconSliders(
    color: Color,
    modifier: Modifier = Modifier,
    size: Dp = 14.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = w * 0.12f
        drawLine(color, Offset(w * 0.16f, h * 0.30f), Offset(w * 0.84f, h * 0.30f), strokeWidth = sw, cap = StrokeCap.Round)
        drawCircle(color, radius = w * 0.12f, center = Offset(w * 0.36f, h * 0.30f))
        drawLine(color, Offset(w * 0.16f, h * 0.70f), Offset(w * 0.84f, h * 0.70f), strokeWidth = sw, cap = StrokeCap.Round)
        drawCircle(color, radius = w * 0.12f, center = Offset(w * 0.64f, h * 0.70f))
    }
}

@Composable
fun IconWaveChart(
    color: Color,
    modifier: Modifier = Modifier,
    size: Dp = 14.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val p = Path().apply {
            moveTo(w * 0.12f, h * 0.66f)
            cubicTo(w * 0.28f, h * 0.66f, w * 0.30f, h * 0.26f, w * 0.46f, h * 0.26f)
            cubicTo(w * 0.60f, h * 0.26f, w * 0.62f, h * 0.72f, w * 0.76f, h * 0.50f)
            lineTo(w * 0.88f, h * 0.32f)
        }
        drawPath(p, color = color, style = Stroke(width = w * 0.13f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun IconPlusMinus(
    isPlus: Boolean,
    color: Color,
    modifier: Modifier = Modifier,
    size: Dp = 12.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = w * 0.15f
        drawLine(color, Offset(w * 0.20f, h * 0.5f), Offset(w * 0.80f, h * 0.5f), strokeWidth = sw, cap = StrokeCap.Round)
        if (isPlus) {
            drawLine(color, Offset(w * 0.5f, h * 0.20f), Offset(w * 0.5f, h * 0.80f), strokeWidth = sw, cap = StrokeCap.Round)
        }
    }
}

@Composable
fun IconBack(
    color: Color,
    modifier: Modifier = Modifier,
    size: Dp = 13.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val p = Path().apply {
            moveTo(w * 0.64f, h * 0.22f)
            lineTo(w * 0.32f, h * 0.50f)
            lineTo(w * 0.64f, h * 0.78f)
        }
        drawPath(p, color = color, style = Stroke(width = w * 0.15f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun IconStopCheck(
    color: Color,
    modifier: Modifier = Modifier,
    size: Dp = 18.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val p = Path().apply {
            moveTo(w * 0.22f, h * 0.52f)
            lineTo(w * 0.42f, h * 0.73f)
            lineTo(w * 0.80f, h * 0.29f)
        }
        drawPath(p, color = color, style = Stroke(width = w * 0.15f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun IconMoonSnooze(
    color: Color,
    modifier: Modifier = Modifier,
    size: Dp = 14.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val p = Path().apply {
            moveTo(w * 0.62f, h * 0.18f)
            cubicTo(w * 0.34f, h * 0.20f, w * 0.18f, h * 0.44f, w * 0.24f, h * 0.68f)
            cubicTo(w * 0.30f, h * 0.86f, w * 0.56f, h * 0.90f, w * 0.76f, h * 0.74f)
            cubicTo(w * 0.54f, h * 0.76f, w * 0.42f, h * 0.58f, w * 0.46f, h * 0.38f)
            cubicTo(w * 0.48f, h * 0.28f, w * 0.54f, h * 0.22f, w * 0.62f, h * 0.18f)
            close()
        }
        drawPath(p, color = color)
    }
}

@Composable
fun IconSparkPlay(
    color: Color,
    modifier: Modifier = Modifier,
    size: Dp = 13.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val p = Path().apply {
            moveTo(w * 0.28f, h * 0.18f)
            lineTo(w * 0.82f, h * 0.50f)
            lineTo(w * 0.28f, h * 0.82f)
            close()
        }
        drawPath(p, color = color)
    }
}
