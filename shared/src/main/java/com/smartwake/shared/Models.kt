package com.smartwake.shared

import kotlinx.serialization.Serializable

@Serializable
enum class Sensitivity(
    val label: String,
    val motionThreshold: Float,
    val hrRiseThresholdBpm: Float,
    val requiredEpochs: Int
) {
    LOW("Low", motionThreshold = 0.55f, hrRiseThresholdBpm = 6.0f, requiredEpochs = 2),
    MEDIUM("Med", motionThreshold = 0.35f, hrRiseThresholdBpm = 4.0f, requiredEpochs = 2),
    HIGH("High", motionThreshold = 0.22f, hrRiseThresholdBpm = 2.5f, requiredEpochs = 1)
}

@Serializable
enum class VibrationIntensity(
    val label: String,
    val scale: Float
) {
    GENTLE("Gentle", 0.45f),
    BALANCED("Balanced", 0.75f),
    STRONG("Strong", 1.0f)
}

@Serializable
enum class VibrationPattern(
    val label: String,
    val subtitle: String
) {
    DAWN_RAMP("Dawn Ramp", "Gradual sunrise build"),
    HEARTBEAT("Heartbeat", "Soft double pulse"),
    OCEAN_WAVE("Ocean Wave", "Long rolling swells"),
    CRISP_TAP("Crisp Tap", "Rhythmic light taps")
}

@Serializable
data class AlarmConfig(
    val hour: Int = 7,
    val minute: Int = 0,
    val windowMinutes: Int = 30,
    val sensitivity: Sensitivity = Sensitivity.MEDIUM,
    val vibrationIntensity: VibrationIntensity = VibrationIntensity.BALANCED,
    val vibrationPattern: VibrationPattern = VibrationPattern.DAWN_RAMP,
    val enabled: Boolean = true,
    val targetEpochMillis: Long = 0L
)

@Serializable
enum class SleepStageEstimate {
    AWAKE,
    LIGHT,
    DEEP,
    REM_LIKELY
}

@Serializable
enum class AlarmSoundCategory(
    val label: String,
    val subtitle: String
) {
    DEFAULT("Default", "System alarm tone"),
    NATURE("Nature", "Rain, ocean, wind"),
    BIRDS("Birds", "Morning birdsong"),
    COMPUTER("Computer", "Retro & synth chimes"),
    AMBIENT("Ambient", "Soft pads & drones"),
    CUSTOM("Custom", "Your own audio files")
}

@Serializable
data class QolSettings(
    val holdToDismiss: Boolean = true,
    val snoozeMinutes: Int = 5,
    val watchSpeakerBackup: Boolean = true,
    val gradualVolumeFadeIn: Boolean = true
)

@Serializable
data class EpochSample(
    val timestampMs: Long,
    val motionVariance: Float,
    val heartRateBpm: Float,
    val lightSleepScore: Float,
    val isCalibration: Boolean,
    val hrVariability: Float = 0f,
    val stillnessSeconds: Int = 0,
    val estimatedStage: SleepStageEstimate = SleepStageEstimate.LIGHT
)

@Serializable
enum class WakeTriggerReason {
    LIGHT_SLEEP_DETECTED,
    HARD_DEADLINE_FAILSAFE,
    SNOOZE_DEADLINE
}

@Serializable
data class WakeSessionLog(
    val sessionId: String,
    val targetTimeMs: Long,
    val triggeredTimeMs: Long,
    val triggerReason: WakeTriggerReason,
    val baselineHrBpm: Float,
    val baselineMotion: Float,
    val epochs: List<EpochSample> = emptyList(),
    val sleepDetectedAtMs: Long = 0L,
    val stillnessMinutes: Int = 0,
    val deepEpochs: Int = 0,
    val lightEpochs: Int = 0,
    val remEpochs: Int = 0,
    val awakeEpochs: Int = 0,
    val wasDismissedByUser: Boolean = true
)
