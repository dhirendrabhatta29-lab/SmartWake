package com.smartwake.app

import android.content.Context
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.smartwake.shared.VibrationIntensity
import com.smartwake.shared.VibrationPattern
import kotlin.math.roundToInt

object HapticPatterns {
    fun getVibrator(context: Context): Vibrator {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java).defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Vibrator::class.java)
        }
    }

    fun buildAlarmEffect(
        pattern: VibrationPattern,
        intensity: VibrationIntensity,
        repeat: Boolean = true
    ): VibrationEffect {
        val (timings, baseAmps, repeatIdx) = when (pattern) {
            VibrationPattern.DAWN_RAMP -> Triple(
                longArrayOf(0, 220, 780, 320, 680, 460, 540, 620, 480),
                intArrayOf(0, 75, 0, 130, 0, 195, 0, 255, 0),
                5
            )
            VibrationPattern.HEARTBEAT -> Triple(
                longArrayOf(0, 130, 120, 190, 860, 130, 120, 190, 860),
                intArrayOf(0, 180, 0, 255, 0, 180, 0, 255, 0),
                0
            )
            VibrationPattern.OCEAN_WAVE -> Triple(
                longArrayOf(0, 180, 180, 240, 240, 180, 620),
                intArrayOf(0, 90, 165, 255, 165, 90, 0),
                0
            )
            VibrationPattern.CRISP_TAP -> Triple(
                longArrayOf(0, 90, 140, 90, 140, 90, 650),
                intArrayOf(0, 220, 0, 220, 0, 255, 0),
                0
            )
        }

        val scaledAmps = IntArray(baseAmps.size) { idx ->
            val raw = baseAmps[idx]
            if (raw == 0) 0 else (raw * intensity.scale).roundToInt().coerceIn(24, 255)
        }

        val finalRepeat = if (repeat) repeatIdx else -1
        return VibrationEffect.createWaveform(timings, scaledAmps, finalRepeat)
    }

    fun startAlarmVibration(
        context: Context,
        pattern: VibrationPattern,
        intensity: VibrationIntensity
    ): Vibrator {
        val vibrator = getVibrator(context)
        val effect = buildAlarmEffect(pattern, intensity, repeat = true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val attrs = VibrationAttributes.Builder()
                .setUsage(VibrationAttributes.USAGE_ALARM)
                .build()
            vibrator.vibrate(effect, attrs)
        } else {
            vibrator.vibrate(effect)
        }
        return vibrator
    }

    fun playShortSample(
        context: Context,
        pattern: VibrationPattern,
        intensity: VibrationIntensity
    ) {
        val vibrator = getVibrator(context)
        vibrator.cancel()
        val effect = when (pattern) {
            VibrationPattern.DAWN_RAMP -> VibrationEffect.createWaveform(
                longArrayOf(0, 120, 120, 180),
                intArrayOf(
                    0,
                    (110 * intensity.scale).roundToInt().coerceIn(24, 255),
                    0,
                    (240 * intensity.scale).roundToInt().coerceIn(24, 255)
                ),
                -1
            )
            VibrationPattern.HEARTBEAT -> VibrationEffect.createWaveform(
                longArrayOf(0, 110, 100, 160),
                intArrayOf(
                    0,
                    (175 * intensity.scale).roundToInt().coerceIn(24, 255),
                    0,
                    (255 * intensity.scale).roundToInt().coerceIn(24, 255)
                ),
                -1
            )
            VibrationPattern.OCEAN_WAVE -> VibrationEffect.createWaveform(
                longArrayOf(0, 140, 180, 140),
                intArrayOf(
                    0,
                    (120 * intensity.scale).roundToInt().coerceIn(24, 255),
                    (255 * intensity.scale).roundToInt().coerceIn(24, 255),
                    (110 * intensity.scale).roundToInt().coerceIn(24, 255)
                ),
                -1
            )
            VibrationPattern.CRISP_TAP -> VibrationEffect.createWaveform(
                longArrayOf(0, 75, 110, 75, 110, 75),
                intArrayOf(
                    0,
                    (220 * intensity.scale).roundToInt().coerceIn(24, 255),
                    0,
                    (220 * intensity.scale).roundToInt().coerceIn(24, 255),
                    0,
                    (255 * intensity.scale).roundToInt().coerceIn(24, 255)
                ),
                -1
            )
        }
        vibrator.vibrate(effect)
    }
}
