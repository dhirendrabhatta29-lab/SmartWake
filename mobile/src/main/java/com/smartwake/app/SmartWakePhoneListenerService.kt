package com.smartwake.app

import android.content.Intent
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import com.smartwake.shared.AlarmConfig
import com.smartwake.shared.DataLayerPaths
import com.smartwake.shared.WakeSessionLog
import kotlinx.serialization.json.Json

class SmartWakePhoneListenerService : WearableListenerService() {
    private val json = Json { ignoreUnknownKeys = true }

    override fun onDataChanged(dataEvents: DataEventBuffer) {
        for (event in dataEvents) {
            if (event.type != DataEvent.TYPE_CHANGED) continue
            val path = event.dataItem.uri.path ?: continue
            val payload = DataMapItem.fromDataItem(event.dataItem)
                .dataMap
                .getString(DataLayerPaths.KEY_JSON) ?: continue

            when (path) {
                DataLayerPaths.ALARM_CONFIG -> {
                    runCatching { json.decodeFromString<AlarmConfig>(payload) }
                        .onSuccess { cfg ->
                            PhoneStorage.saveSyncedConfig(this, cfg)
                            PhoneFailsafeScheduler.syncFromWatchConfig(this, cfg)
                        }
                }
                DataLayerPaths.SESSION_LOG -> {
                    runCatching { json.decodeFromString<WakeSessionLog>(payload) }
                        .onSuccess { log ->
                            PhoneStorage.appendSessionLog(this, log)
                        }
                }
            }
        }
    }

    override fun onMessageReceived(messageEvent: MessageEvent) {
        when (messageEvent.path) {
            DataLayerPaths.ALARM_FIRED -> {
                // Record watch ring time; keep failsafe armed until user actually dismisses/snoozes
                val firedAt = String(messageEvent.data).toLongOrNull() ?: System.currentTimeMillis()
                PhoneStorage.saveLastWatchFire(this, firedAt)
            }
            DataLayerPaths.ALARM_DISMISSED -> {
                PhoneFailsafeScheduler.cancelFailsafe(this)
                if (PhoneAlarmService.isRinging.value) {
                    startService(
                        Intent(this, PhoneAlarmService::class.java).apply {
                            action = PhoneAlarmService.ACTION_DISMISS
                        }
                    )
                }
            }
            DataLayerPaths.ALARM_UNANSWERED -> {
                if (PhoneStorage.isFailsafeEnabled(this) && !PhoneAlarmService.isRinging.value) {
                    val svc = Intent(this, PhoneAlarmService::class.java).apply {
                        action = PhoneAlarmService.ACTION_START_ALARM
                        putExtra(PhoneAlarmService.EXTRA_IS_TEST, false)
                        putExtra(PhoneAlarmService.EXTRA_IS_SNOOZE, false)
                    }
                    runCatching {
                        androidx.core.content.ContextCompat.startForegroundService(this, svc)
                    }
                }
            }
        }
    }
}
