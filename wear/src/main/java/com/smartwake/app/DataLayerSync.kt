package com.smartwake.app

import android.content.Context
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.smartwake.shared.AlarmConfig
import com.smartwake.shared.DataLayerPaths
import com.smartwake.shared.WakeSessionLog
import kotlinx.coroutines.tasks.await
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

object DataLayerSync {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun syncAlarmConfig(context: Context, config: AlarmConfig) {
        runCatching {
            val req = PutDataMapRequest.create(DataLayerPaths.ALARM_CONFIG).apply {
                dataMap.putString(DataLayerPaths.KEY_JSON, json.encodeToString(config))
                dataMap.putLong(DataLayerPaths.KEY_TIMESTAMP, System.currentTimeMillis())
            }.asPutDataRequest().setUrgent()
            Wearable.getDataClient(context).putDataItem(req).await()
        }
    }

    suspend fun notifyAlarmFired(context: Context, firedAtMs: Long) {
        sendTimestampMessage(context, DataLayerPaths.ALARM_FIRED, firedAtMs)
    }

    suspend fun notifyAlarmDismissed(context: Context, dismissedAtMs: Long) {
        sendTimestampMessage(context, DataLayerPaths.ALARM_DISMISSED, dismissedAtMs)
    }

    suspend fun notifyAlarmUnanswered(context: Context, atMs: Long) {
        sendTimestampMessage(context, DataLayerPaths.ALARM_UNANSWERED, atMs)
    }

    private suspend fun sendTimestampMessage(context: Context, path: String, timestampMs: Long) {
        runCatching {
            val nodes = Wearable.getNodeClient(context).connectedNodes.await()
            val payload = timestampMs.toString().toByteArray()
            nodes.forEach { node ->
                Wearable.getMessageClient(context)
                    .sendMessage(node.id, path, payload)
                    .await()
            }
        }
    }

    suspend fun syncSessionLog(context: Context, log: WakeSessionLog) {
        runCatching {
            val req = PutDataMapRequest.create(DataLayerPaths.SESSION_LOG).apply {
                dataMap.putString(DataLayerPaths.KEY_JSON, json.encodeToString(log))
                dataMap.putLong(DataLayerPaths.KEY_TIMESTAMP, System.currentTimeMillis())
            }.asPutDataRequest().setUrgent()
            Wearable.getDataClient(context).putDataItem(req).await()
        }
    }
}
