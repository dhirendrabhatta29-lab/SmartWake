package com.smartwake.app

import android.content.Context
import com.smartwake.shared.AlarmConfig
import com.smartwake.shared.QolSettings
import com.smartwake.shared.WakeSessionLog
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

object AlarmStorage {
    private const val PREFS = "smartwake_prefs"
    private const val KEY_CONFIG = "alarm_config"
    private const val KEY_LAST_LOG = "last_session_log"
    private const val KEY_QOL = "qol_settings"

    private val json = Json { ignoreUnknownKeys = true }

    fun saveConfig(context: Context, config: AlarmConfig) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_CONFIG, json.encodeToString(config))
            .apply()
    }

    fun loadConfig(context: Context): AlarmConfig {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_CONFIG, null) ?: return AlarmConfig(enabled = true)
        return runCatching { json.decodeFromString<AlarmConfig>(raw) }.getOrDefault(AlarmConfig(enabled = true))
    }

    fun saveLastLog(context: Context, log: WakeSessionLog) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LAST_LOG, json.encodeToString(log))
            .apply()
    }

    fun loadLastLog(context: Context): WakeSessionLog? {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_LAST_LOG, null) ?: return null
        return runCatching { json.decodeFromString<WakeSessionLog>(raw) }.getOrNull()
    }

    fun markLastLogDismissed(context: Context, dismissed: Boolean): WakeSessionLog? {
        val log = loadLastLog(context) ?: return null
        val updated = log.copy(wasDismissedByUser = dismissed)
        saveLastLog(context, updated)
        return updated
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
}
