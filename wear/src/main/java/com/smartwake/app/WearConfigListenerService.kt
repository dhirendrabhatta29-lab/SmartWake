package com.smartwake.app

import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.WearableListenerService
import com.smartwake.shared.DataLayerPaths
import com.smartwake.shared.QolSettings
import kotlinx.serialization.json.Json

class WearConfigListenerService : WearableListenerService() {
    private val json = Json { ignoreUnknownKeys = true }

    override fun onDataChanged(dataEvents: DataEventBuffer) {
        for (event in dataEvents) {
            if (event.type != DataEvent.TYPE_CHANGED) continue
            val path = event.dataItem.uri.path ?: continue
            if (path == DataLayerPaths.QOL_SETTINGS) {
                val payload = DataMapItem.fromDataItem(event.dataItem)
                    .dataMap
                    .getString(DataLayerPaths.KEY_JSON) ?: continue
                runCatching { json.decodeFromString<QolSettings>(payload) }
                    .onSuccess { settings ->
                        AlarmStorage.saveQolSettings(this, settings)
                    }
            }
        }
    }
}
