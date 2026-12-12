package com.smartwake.app

import com.smartwake.shared.EpochSample
import com.smartwake.shared.Sensitivity
import kotlin.math.abs
import kotlin.math.sqrt

class LightSleepClassifier(
    private val sensitivity: Sensitivity,
    private val calibrationEndMs: Long
) {
    private var gravity = 9.81f
    private val epochMotionSamples = mutableListOf<Float>()
    private val epochHrSamples = mutableListOf<Float>()

    private val baselineHrValues = mutableListOf<Float>()
    private val baselineMotionValues = mutableListOf<Float>()

    var baselineHrBpm: Float = 60f
        private set
    var baselineMotion: Float = 0.05f
        private set

    private var consecutiveLightEpochs = 0
    val history = mutableListOf<EpochSample>()

    fun onAccelerometer(x: Float, y: Float, z: Float) {
        val mag = sqrt(x * x + y * y + z * z)
        gravity = 0.9f * gravity + 0.1f * mag
        val linear = abs(mag - gravity)
        epochMotionSamples.add(linear)
    }

    fun onHeartRate(bpm: Float) {
        if (bpm in 35f..180f) {
            epochHrSamples.add(bpm)
        }
    }

    fun evaluateEpoch(nowMs: Long): Boolean {
        val motionVar = if (epochMotionSamples.isNotEmpty()) {
            val mean = epochMotionSamples.average().toFloat()
            epochMotionSamples.map { (it - mean) * (it - mean) }.average().toFloat() + mean
        } else 0f

        val avgHr = if (epochHrSamples.isNotEmpty()) {
            epochHrSamples.average().toFloat()
        } else baselineHrBpm

        epochMotionSamples.clear()
        epochHrSamples.clear()

        val isCalibration = nowMs < calibrationEndMs
        if (isCalibration) {
            if (avgHr > 0f) baselineHrValues.add(avgHr)
            baselineMotionValues.add(motionVar)
            if (baselineHrValues.isNotEmpty()) {
                baselineHrBpm = baselineHrValues.sorted()[baselineHrValues.size / 2]
            }
            if (baselineMotionValues.isNotEmpty()) {
                baselineMotion = baselineMotionValues.sorted()[baselineMotionValues.size / 2]
            }
            history.add(EpochSample(nowMs, motionVar, avgHr, 0f, isCalibration = true))
            return false
        }

        val motionDelta = (motionVar - baselineMotion).coerceAtLeast(0f)
        val hrDelta = (avgHr - baselineHrBpm).coerceAtLeast(0f)

        val motionScore = (motionDelta / sensitivity.motionThreshold).coerceIn(0f, 1.5f)
        val hrScore = (hrDelta / sensitivity.hrRiseThresholdBpm).coerceIn(0f, 1.5f)
        val combinedScore = (motionScore * 0.65f) + (hrScore * 0.35f)

        history.add(EpochSample(nowMs, motionVar, avgHr, combinedScore, isCalibration = false))

        if (combinedScore >= 1.0f) {
            consecutiveLightEpochs++
        } else {
            consecutiveLightEpochs = 0
        }

        return consecutiveLightEpochs >= sensitivity.requiredEpochs
    }
}
