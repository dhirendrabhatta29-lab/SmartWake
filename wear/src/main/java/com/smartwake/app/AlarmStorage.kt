package com.smartwake.app

import android.content.Context
import com.smartwake.shared.AlarmConfig
import com.smartwake.shared.WakeSessionLog
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

object AlarmStorage {
    private const val PREFS = "smartwake_prefs"
    private const val KEY_CONFIG = "alarm_config"
    private const val KEY_LAST_LOG = "last_session_log"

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
}
