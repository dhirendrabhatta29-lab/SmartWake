package com.smartwake.app

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class PhoneAlarmActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val isTest = intent.getBooleanExtra(EXTRA_IS_TEST, false)
        val isSnooze = intent.getBooleanExtra(EXTRA_IS_SNOOZE, false)
        val label = when {
            isTest -> "FAILSAFE PREVIEW"
            isSnooze -> "FAILSAFE SNOOZE"
            else -> "WATCH UNREACHABLE • BACKUP ALARM"
        }

        val qol = PhoneStorage.loadQolSettings(this)
        val timeText = SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date())
        setContent {
            MaterialTheme {
                val ringing by PhoneAlarmService.isRinging.collectAsState()
                var sawRinging by remember { mutableStateOf(ringing) }
                LaunchedEffect(ringing) {
                    if (ringing) {
                        sawRinging = true
                    } else if (sawRinging) {
                        finish()
                    }
                }

                PhoneFailsafeRingingScreen(
                    timeText = timeText,
                    subtitle = label,
                    snoozeMinutes = qol.snoozeMinutes,
                    holdToDismiss = qol.holdToDismiss,
                    onSnooze = {
                        sendServiceAction(PhoneAlarmService.ACTION_SNOOZE, isTest)
                        finish()
                    },
                    onDismiss = {
                        sendServiceAction(PhoneAlarmService.ACTION_DISMISS, isTest)
                        finish()
                    }
                )
            }
        }
    }

    private fun sendServiceAction(action: String, isTest: Boolean) {
        val svc = Intent(this, PhoneAlarmService::class.java).apply {
            this.action = action
            putExtra(PhoneAlarmService.EXTRA_IS_TEST, isTest)
        }
        startService(svc)
    }

    companion object {
        const val EXTRA_IS_TEST = "extra_is_test"
        const val EXTRA_IS_SNOOZE = "extra_is_snooze"
    }
}

@Composable
private fun PhoneFailsafeRingingScreen(
    timeText: String,
    subtitle: String,
    snoozeMinutes: Int,
    holdToDismiss: Boolean,
    onSnooze: () -> Unit,
    onDismiss: () -> Unit
) {
    val transition = rememberInfiniteTransition(label = "phoneAlarmGlow")
    val pulse by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(2200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse"
    )
    var holdProgress by remember { mutableFloatStateOf(0f) }
    val coroutineScope = rememberCoroutineScope()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF04070D))
    ) {
        // Blurred ambient sunrise orbs
        Box(
            modifier = Modifier
                .size(320.dp)
                .align(Alignment.TopCenter)
                .offset(y = (60 + pulse * 24).dp)
                .blur(90.dp, edgeTreatment = BlurredEdgeTreatment.Unbounded)
                .background(Color(0xFFF59E0B).copy(alpha = 0.28f + pulse * 0.12f), CircleShape)
        )
        Box(
            modifier = Modifier
                .size(260.dp)
                .align(Alignment.BottomCenter)
                .offset(y = (-40).dp)
                .blur(90.dp, edgeTreatment = BlurredEdgeTreatment.Unbounded)
                .background(Color(0xFF5EEAD4).copy(alpha = 0.20f + pulse * 0.10f), CircleShape)
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 28.dp, vertical = 72.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Color(0x22FCD34D))
                    .border(1.dp, Color(0x55FCD34D), RoundedCornerShape(50))
                    .padding(horizontal = 16.dp, vertical = 7.dp)
            ) {
                Text(
                    text = subtitle,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.2.sp,
                    color = Color(0xFFFCD34D)
                )
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = timeText,
                    fontSize = 54.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFFF8FAFC),
                    letterSpacing = (-1.5).sp
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "SmartWake Dead-Watch Failsafe",
                    fontSize = 14.sp,
                    color = Color(0xFF94A3B8)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(58.dp)
                        .clip(RoundedCornerShape(28.dp))
                        .background(Color(0x20FFFFFF))
                        .border(1.dp, Color(0x38FFFFFF), RoundedCornerShape(28.dp))
                        .clickable(onClick = onSnooze),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Snooze ${snoozeMinutes}m",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFFF8FAFC)
                    )
                }

                val dismissModifier = if (holdToDismiss) {
                    Modifier
                        .weight(1f)
                        .height(58.dp)
                        .clip(RoundedCornerShape(28.dp))
                        .background(
                            Brush.horizontalGradient(listOf(Color(0xFF5EEAD4), Color(0xFF38BDF8)))
                        )
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onPress = {
                                    val job = coroutineScope.launch {
                                        val steps = 28
                                        for (i in 1..steps) {
                                            delay(50L)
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
                } else {
                    Modifier
                        .weight(1f)
                        .height(58.dp)
                        .clip(RoundedCornerShape(28.dp))
                        .background(
                            Brush.horizontalGradient(listOf(Color(0xFF5EEAD4), Color(0xFF38BDF8)))
                        )
                        .clickable(onClick = onDismiss)
                }

                Box(
                    modifier = dismissModifier,
                    contentAlignment = Alignment.Center
                ) {
                    if (holdToDismiss && holdProgress > 0f) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color(0x44031719))
                                .padding(end = ((1f - holdProgress) * 140).dp)
                        )
                    }
                    Text(
                        text = if (holdToDismiss) {
                            if (holdProgress > 0f) "Holding..." else "Hold to Dismiss"
                        } else {
                            "Dismiss"
                        },
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF031719)
                    )
                }
            }
        }
    }
}

