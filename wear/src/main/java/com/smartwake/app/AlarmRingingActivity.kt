package com.smartwake.app

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Text
import com.smartwake.app.ui.FormattedTime
import com.smartwake.app.ui.GlassCircleButton
import com.smartwake.app.ui.GlassSurfaceBox
import com.smartwake.app.ui.IconMoonSnooze
import com.smartwake.app.ui.IconStopCheck
import com.smartwake.app.ui.SmartWakePalette
import com.smartwake.app.ui.formatTimeForDevice
import com.smartwake.shared.WakeTriggerReason
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Calendar

class AlarmRingingActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val cfg = AlarmStorage.loadConfig(this)
        val qol = AlarmStorage.loadQolSettings(this)
        val reasonName = intent.getStringExtra(EXTRA_REASON) ?: WakeTriggerReason.HARD_DEADLINE_FAILSAFE.name
        val reason = runCatching { WakeTriggerReason.valueOf(reasonName) }.getOrNull()
        val subtitle = when (reason) {
            WakeTriggerReason.LIGHT_SLEEP_DETECTED -> "Light sleep"
            WakeTriggerReason.SNOOZE_DEADLINE -> "Snooze done"
            else -> "Wake time"
        }
        val isTest = intent.getBooleanExtra(EXTRA_IS_TEST, false)

        val now = Calendar.getInstance()
        val formatted = formatTimeForDevice(
            this,
            now.get(Calendar.HOUR_OF_DAY),
            now.get(Calendar.MINUTE)
        )

        setContent {
            MaterialTheme {
                val ringing by AlarmRingingService.isRinging.collectAsState()
                var sawRinging by remember { mutableStateOf(ringing) }
                LaunchedEffect(ringing) {
                    if (ringing) {
                        sawRinging = true
                    } else if (sawRinging) {
                        finish()
                    }
                }

                AlarmRingingScreen(
                    formatted = formatted,
                    subtitle = if (isTest) "${cfg.vibrationPattern.label} • ${cfg.vibrationIntensity.label}" else subtitle,
                    snoozeMinutes = qol.snoozeMinutes,
                    holdToDismiss = qol.holdToDismiss,
                    onSnooze = {
                        sendServiceAction(AlarmRingingService.ACTION_SNOOZE, isTest)
                        finish()
                    },
                    onDismiss = {
                        sendServiceAction(AlarmRingingService.ACTION_DISMISS, isTest)
                        finish()
                    }
                )
            }
        }
    }

    private fun sendServiceAction(action: String, isTest: Boolean) {
        val svc = Intent(this, AlarmRingingService::class.java).apply {
            this.action = action
            putExtra(AlarmRingingService.EXTRA_IS_TEST, isTest)
        }
        startService(svc)
    }

    companion object {
        const val EXTRA_REASON = "extra_reason"
        const val EXTRA_IS_TEST = "extra_is_test"
    }
}

@Composable
private fun AlarmRingingScreen(
    formatted: FormattedTime,
    subtitle: String,
    snoozeMinutes: Int,
    holdToDismiss: Boolean,
    onSnooze: () -> Unit,
    onDismiss: () -> Unit
) {
    val transition = rememberInfiniteTransition(label = "sunriseGlow")
    val breath by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "breathFactor"
    )
    var holdProgress by remember { mutableFloatStateOf(0f) }
    val coroutineScope = rememberCoroutineScope()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    0.0f to SmartWakePalette.DawnWarm.copy(alpha = 0.24f + breath * 0.14f),
                    0.48f to SmartWakePalette.AuroraTeal.copy(alpha = 0.08f + breath * 0.06f),
                    0.88f to SmartWakePalette.PureBlack
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 34.dp, bottom = 30.dp, start = 24.dp, end = 24.dp)
        ) {
            Text(
                text = subtitle.uppercase(),
                fontSize = 9.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.1.sp,
                color = SmartWakePalette.DawnAmber.copy(alpha = 0.90f)
            )

            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = "${formatted.hourText}:${formatted.minuteText}",
                    fontSize = 36.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = SmartWakePalette.TextPrimary,
                    letterSpacing = (-1).sp
                )
                if (formatted.period != null) {
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = formatted.period,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = SmartWakePalette.DawnAmber,
                        modifier = Modifier.padding(bottom = 6.dp)
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                GlassSurfaceBox(
                    onClick = onSnooze,
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.height(40.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 13.dp)
                    ) {
                        IconMoonSnooze(color = SmartWakePalette.TextSecondary, size = 13.dp)
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = "${snoozeMinutes}m",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = SmartWakePalette.TextPrimary
                        )
                    }
                }

                Spacer(Modifier.width(12.dp))

                if (holdToDismiss) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(50.dp)
                            .pointerInput(Unit) {
                                detectTapGestures(
                                    onPress = {
                                        val job = coroutineScope.launch {
                                            val steps = 28
                                            val stepMs = 50L // 1.4s hold
                                            for (i in 1..steps) {
                                                delay(stepMs)
                                                holdProgress = i.toFloat() / steps
                                            }
                                            onDismiss()
                                        }
                                        tryAwaitRelease()
                                        job.cancel()
                                        holdProgress = 0f
                                    }
                                )
                            }
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            drawCircle(
                                color = SmartWakePalette.AuroraTeal.copy(alpha = 0.22f),
                                style = Stroke(width = 3.dp.toPx())
                            )
                            if (holdProgress > 0f) {
                                drawArc(
                                    color = SmartWakePalette.AuroraTeal,
                                    startAngle = -90f,
                                    sweepAngle = 360f * holdProgress,
                                    useCenter = false,
                                    style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
                                )
                            }
                        }
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(40.dp)
                                .background(SmartWakePalette.AuroraTeal, androidx.compose.foundation.shape.CircleShape)
                        ) {
                            IconStopCheck(color = SmartWakePalette.TextOnAccent, size = 18.dp)
                        }
                    }
                } else {
                    GlassCircleButton(
                        onClick = onDismiss,
                        accentColor = SmartWakePalette.AuroraTeal,
                        filledAccent = true,
                        modifier = Modifier.size(44.dp)
                    ) {
                        IconStopCheck(color = SmartWakePalette.TextOnAccent, size = 19.dp)
                    }
                }
            }
        }
    }
}
