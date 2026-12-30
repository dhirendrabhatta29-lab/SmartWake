package com.smartwake.app

import com.smartwake.shared.EpochSample
import com.smartwake.shared.Sensitivity
import com.smartwake.shared.SleepStageEstimate
import kotlin.math.abs
import kotlin.math.sqrt

class LightSleepClassifier(
    private val sensitivity: Sensitivity,
    private val calibrationEndMs: Long
) {
    private val lock = Any()
    private var gravity = 9.81f
    private val epochMotionSamples = mutableListOf<Float>()
    private val epochHrSamples = mutableListOf<Float>()

    private val baselineHrValues = mutableListOf<Float>()
    private val baselineMotionValues = mutableListOf<Float>()

    var baselineHrBpm: Float = 0f
        private set
    var baselineMotion: Float = 0.05f
        private set
    var sleepDetectedAtMs: Long = 0L
        private set

    private var stillnessSeconds = 0
    private var maxStillnessSeconds = 0
    private var consecutiveLightEpochs = 0
    private val recentActiveScores = ArrayDeque<Float>(4)
    private val history = mutableListOf<EpochSample>()

    fun snapshotHistory(): List<EpochSample> = synchronized(lock) { history.toList() }

    val maxStillnessMinutes: Int
        get() = synchronized(lock) { maxStillnessSeconds / 60 }

    fun stageCounts(): StageCounts = synchronized(lock) {
        var deep = 0
        var light = 0
        var rem = 0
        var awake = 0
        history.forEach { sample ->
            when (sample.estimatedStage) {
                SleepStageEstimate.DEEP -> deep++
                SleepStageEstimate.LIGHT -> light++
                SleepStageEstimate.REM_LIKELY -> rem++
                SleepStageEstimate.AWAKE -> awake++
            }
        }
        StageCounts(deep = deep, light = light, rem = rem, awake = awake)
    }

    data class StageCounts(val deep: Int, val light: Int, val rem: Int, val awake: Int)

    fun onAccelerometer(x: Float, y: Float, z: Float) {
        val mag = sqrt(x * x + y * y + z * z)
        synchronized(lock) {
            gravity = 0.9f * gravity + 0.1f * mag
            val linear = abs(mag - gravity)
            epochMotionSamples.add(linear)
        }
    }

    fun onHeartRate(bpm: Float) {
        if (bpm in 35f..180f) {
            synchronized(lock) {
                epochHrSamples.add(bpm)
            }
        }
    }

    fun evaluateEpoch(nowMs: Long): Boolean = synchronized(lock) {
        val motionVar = if (epochMotionSamples.isNotEmpty()) {
            val mean = epochMotionSamples.average().toFloat()
            epochMotionSamples.map { (it - mean) * (it - mean) }.average().toFloat() + mean
        } else 0f

        val hasCurrentHr = epochHrSamples.isNotEmpty()
        val avgHr = if (hasCurrentHr) {
            epochHrSamples.average().toFloat()
        } else if (baselineHrValues.isNotEmpty()) {
            baselineHrBpm
        } else {
            0f
        }

        val hrVariability = if (epochHrSamples.size >= 2) {
            var sumDiff = 0f
            for (i in 1 until epochHrSamples.size) {
                sumDiff += abs(epochHrSamples[i] - epochHrSamples[i - 1])
            }
            sumDiff / (epochHrSamples.size - 1)
        } else {
            0f
        }

        epochMotionSamples.clear()
        epochHrSamples.clear()

        // Track continuous stillness (30s per epoch) to detect sleep onset
        if (motionVar <= baselineMotion + 0.08f) {
            stillnessSeconds += 30
            if (stillnessSeconds > maxStillnessSeconds) {
                maxStillnessSeconds = stillnessSeconds
            }
            if (sleepDetectedAtMs == 0L && stillnessSeconds >= 180) {
                sleepDetectedAtMs = nowMs
            }
        } else if (motionVar > baselineMotion + sensitivity.motionThreshold) {
            stillnessSeconds = 0
        }

        val motionDelta = (motionVar - baselineMotion).coerceAtLeast(0f)
        val stage = when {
            motionVar > baselineMotion + sensitivity.motionThreshold * 1.3f -> SleepStageEstimate.AWAKE
            motionDelta <= 0.06f && stillnessSeconds >= 300 && hrVariability < 2.0f -> SleepStageEstimate.DEEP
            motionDelta <= 0.12f && hrVariability >= 2.5f -> SleepStageEstimate.REM_LIKELY
            else -> SleepStageEstimate.LIGHT
        }

        val isCalibration = nowMs < calibrationEndMs
        if (isCalibration) {
            if (hasCurrentHr) baselineHrValues.add(avgHr)
            baselineMotionValues.add(motionVar)
            if (baselineHrValues.isNotEmpty()) {
                baselineHrBpm = baselineHrValues.sorted()[baselineHrValues.size / 2]
            }
            if (baselineMotionValues.isNotEmpty()) {
                baselineMotion = baselineMotionValues.sorted()[baselineMotionValues.size / 2]
            }
            history.add(
                EpochSample(
                    timestampMs = nowMs,
                    motionVariance = motionVar,
                    heartRateBpm = avgHr,
                    lightSleepScore = 0f,
                    isCalibration = true,
                    hrVariability = hrVariability,
                    stillnessSeconds = stillnessSeconds,
                    estimatedStage = stage
                )
            )
            return@synchronized false
        }

        val hrDelta = (avgHr - baselineHrBpm).coerceAtLeast(0f)
        val motionScore = (motionDelta / sensitivity.motionThreshold).coerceIn(0f, 2.0f)
        val combinedScore = if (hasCurrentHr && baselineHrValues.isNotEmpty()) {
            val hrScore = (hrDelta / sensitivity.hrRiseThresholdBpm).coerceIn(0f, 1.5f)
            (motionScore * 0.65f) + (hrScore * 0.35f)
        } else {
            motionScore
        }

        history.add(
            EpochSample(
                timestampMs = nowMs,
                motionVariance = motionVar,
                heartRateBpm = avgHr,
                lightSleepScore = combinedScore,
                isCalibration = false,
                hrVariability = hrVariability,
                stillnessSeconds = stillnessSeconds,
                estimatedStage = stage
            )
        )

        if (combinedScore >= 1.0f) {
            consecutiveLightEpochs++
        } else {
            consecutiveLightEpochs = 0
        }

        recentActiveScores.addLast(combinedScore)
        if (recentActiveScores.size > 4) {
            recentActiveScores.removeFirst()
        }
        val elevatedInWindow = recentActiveScores.count { it >= 0.88f }

        // Trigger on: strong single wake spike, required consecutive epochs, or sustained restlessness (2 of last 4 epochs)
        combinedScore >= 1.35f ||
            consecutiveLightEpochs >= sensitivity.requiredEpochs ||
            elevatedInWindow >= 2
    }
}
