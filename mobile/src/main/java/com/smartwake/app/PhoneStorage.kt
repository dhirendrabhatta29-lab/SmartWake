package com.smartwake.app

import android.content.Context
import com.smartwake.shared.AlarmConfig
import com.smartwake.shared.AlarmSoundCategory
import com.smartwake.shared.EpochSample
import com.smartwake.shared.QolSettings
import com.smartwake.shared.WakeSessionLog
import com.smartwake.shared.WakeTriggerReason
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.math.sin

object PhoneStorage {
    private const val PREFS = "smartwake_mobile_prefs"
    private const val KEY_SYNCED_CONFIG = "synced_watch_config"
    private const val KEY_LOGS = "session_logs_list"
    private const val KEY_FAILSAFE_ENABLED = "failsafe_enabled"
    private const val KEY_LAST_WATCH_FIRE = "last_watch_fire_ms"
    private const val KEY_QOL = "qol_settings"
    private const val KEY_SOUND_CATEGORY = "active_sound_category"
    private const val KEY_CYCLE_SOUNDS = "cycle_sounds_enabled"
    private const val KEY_SOUND_INDEX_PREFIX = "sound_index_"
    private const val KEY_GEMINI_API_KEY = "gemini_api_key"
    private const val KEY_AI_CACHE_PREFIX = "ai_explanation_"

    private val json = Json { ignoreUnknownKeys = true }

    fun saveSyncedConfig(context: Context, config: AlarmConfig) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SYNCED_CONFIG, json.encodeToString(config))
            .apply()
    }

    fun loadSyncedConfig(context: Context): AlarmConfig? {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_SYNCED_CONFIG, null) ?: return null
        return runCatching { json.decodeFromString<AlarmConfig>(raw) }.getOrNull()
    }

    fun setFailsafeEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_FAILSAFE_ENABLED, enabled)
            .apply()
    }

    fun isFailsafeEnabled(context: Context): Boolean {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_FAILSAFE_ENABLED, true)
    }

    fun saveLastWatchFire(context: Context, firedAtMs: Long) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_LAST_WATCH_FIRE, firedAtMs)
            .apply()
    }

    fun loadLastWatchFire(context: Context): Long {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getLong(KEY_LAST_WATCH_FIRE, 0L)
    }

    fun saveQolSettings(context: Context, settings: QolSettings) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_QOL, json.encodeToString(settings))
            .apply()
    }

    fun loadQolSettings(context: Context): QolSettings {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_QOL, null) ?: return QolSettings()
        return runCatching { json.decodeFromString<QolSettings>(raw) }.getOrDefault(QolSettings())
    }

    fun saveActiveSoundCategory(context: Context, category: AlarmSoundCategory) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SOUND_CATEGORY, category.name)
            .apply()
    }

    fun loadActiveSoundCategory(context: Context): AlarmSoundCategory {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_SOUND_CATEGORY, null) ?: return AlarmSoundCategory.DEFAULT
        return runCatching { AlarmSoundCategory.valueOf(raw) }.getOrDefault(AlarmSoundCategory.DEFAULT)
    }

    fun setCycleSoundsEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_CYCLE_SOUNDS, enabled)
            .apply()
    }

    fun isCycleSoundsEnabled(context: Context): Boolean {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_CYCLE_SOUNDS, true)
    }

    fun saveCategorySoundIndex(context: Context, category: AlarmSoundCategory, index: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putInt("$KEY_SOUND_INDEX_PREFIX${category.name}", index)
            .apply()
    }

    fun loadCategorySoundIndex(context: Context, category: AlarmSoundCategory): Int {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt("$KEY_SOUND_INDEX_PREFIX${category.name}", 0)
    }

    fun saveGeminiApiKey(context: Context, key: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_GEMINI_API_KEY, key.trim())
            .apply()
    }

    fun loadGeminiApiKey(context: Context): String {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_GEMINI_API_KEY, "") ?: ""
    }

    fun saveAiExplanation(context: Context, sessionKey: String, explanation: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString("$KEY_AI_CACHE_PREFIX$sessionKey", explanation)
            .apply()
    }

    fun loadAiExplanation(context: Context, sessionKey: String): String? {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString("$KEY_AI_CACHE_PREFIX$sessionKey", null)
    }

    fun appendSessionLog(context: Context, log: WakeSessionLog) {
        val existing = loadSessionLogs(context).toMutableList()
        existing.removeAll { it.sessionId == log.sessionId }
        existing.add(0, log)
        val trimmed = existing.take(30)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LOGS, json.encodeToString(trimmed))
            .apply()
    }

    fun loadSessionLogs(context: Context): List<WakeSessionLog> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_LOGS, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<WakeSessionLog>>(raw) }.getOrDefault(emptyList())
    }

    fun clearSampleLogs(context: Context) {
        val filtered = loadSessionLogs(context).filterNot { it.sessionId.startsWith("sample-") }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LOGS, json.encodeToString(filtered))
            .apply()
    }

    fun createDemoSessionLog(): WakeSessionLog {
        val now = System.currentTimeMillis()
        val targetMs = now - 3 * 3600_000L
        val triggeredMs = targetMs - 14 * 60_000L
        val startMs = targetMs - 45 * 60_000L
        val epochs = (0..62).map { i ->
            val ts = startMs + i * 30_000L
            val isCal = i < 30
            val wave = ((sin(i * 0.22) + 1.0) * 0.35).toFloat()
            val ramp = if (i > 54) (i - 54) * 0.14f else 0f
            val score = if (isCal) 0f else (wave + ramp).coerceIn(0.08f, 1.38f)
            val hr = 54f + (score * 8.5f) + (if (isCal) (i % 3) * 0.4f else 0f)
            val motion = 0.04f + score * 0.38f
            EpochSample(
                timestampMs = ts,
                motionVariance = motion,
                heartRateBpm = hr,
                lightSleepScore = score,
                isCalibration = isCal
            )
        }
        return WakeSessionLog(
            sessionId = "sample-demo-night",
            targetTimeMs = targetMs,
            triggeredTimeMs = triggeredMs,
            triggerReason = WakeTriggerReason.LIGHT_SLEEP_DETECTED,
            baselineHrBpm = 54.5f,
            baselineMotion = 0.05f,
            epochs = epochs
        )
    }
}
