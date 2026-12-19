package com.smartwake.app

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import java.time.Instant
import java.time.temporal.ChronoUnit

data class SamsungHealthSleepSummary(
    val startTimeMs: Long,
    val endTimeMs: Long,
    val totalMinutes: Int,
    val deepMinutes: Int,
    val lightMinutes: Int,
    val remMinutes: Int,
    val awakeMinutes: Int,
    val avgHrBpm: Int,
    val minHrBpm: Int,
    val maxHrBpm: Int,
    val sourceName: String
)

object HealthConnectManager {
    val PERMISSIONS = setOf(
        HealthPermission.getReadPermission(SleepSessionRecord::class),
        HealthPermission.getReadPermission(HeartRateRecord::class)
    )

    fun isAvailable(context: Context): Boolean {
        return HealthConnectClient.getSdkStatus(context) == HealthConnectClient.SDK_AVAILABLE
    }

    suspend fun hasPermissions(context: Context): Boolean {
        if (!isAvailable(context)) return false
        return runCatching {
            val client = HealthConnectClient.getOrCreate(context)
            val granted = client.permissionController.getGrantedPermissions()
            granted.containsAll(PERMISSIONS)
        }.getOrDefault(false)
    }

    suspend fun readLatestSleepSummary(context: Context): SamsungHealthSleepSummary? {
        if (!hasPermissions(context)) return null
        return runCatching {
            val client = HealthConnectClient.getOrCreate(context)
            val now = Instant.now()
            val windowStart = now.minus(36, ChronoUnit.HOURS)
            val sleepResp = client.readRecords(
                ReadRecordsRequest(
                    recordType = SleepSessionRecord::class,
                    timeRangeFilter = TimeRangeFilter.between(windowStart, now)
                )
            )
            val latest = sleepResp.records.maxByOrNull { it.endTime } ?: return null

            var deepSec = 0L
            var lightSec = 0L
            var remSec = 0L
            var awakeSec = 0L
            latest.stages.forEach { stage ->
                val sec = ChronoUnit.SECONDS.between(stage.startTime, stage.endTime).coerceAtLeast(0L)
                when (stage.stage) {
                    SleepSessionRecord.STAGE_TYPE_DEEP -> deepSec += sec
                    SleepSessionRecord.STAGE_TYPE_LIGHT,
                    SleepSessionRecord.STAGE_TYPE_SLEEPING -> lightSec += sec
                    SleepSessionRecord.STAGE_TYPE_REM -> remSec += sec
                    SleepSessionRecord.STAGE_TYPE_AWAKE,
                    SleepSessionRecord.STAGE_TYPE_OUT_OF_BED -> awakeSec += sec
                }
            }

            val totalSessionMin = ChronoUnit.MINUTES.between(latest.startTime, latest.endTime)
                .toInt()
                .coerceAtLeast(0)
            val asleepMin = ((deepSec + lightSec + remSec) / 60L).toInt()
            val finalTotalMin = if (asleepMin > 0) asleepMin else totalSessionMin

            val hrResp = runCatching {
                client.readRecords(
                    ReadRecordsRequest(
                        recordType = HeartRateRecord::class,
                        timeRangeFilter = TimeRangeFilter.between(latest.startTime, latest.endTime)
                    )
                )
            }.getOrNull()

            val bpms = hrResp?.records
                ?.flatMap { it.samples }
                ?.map { it.beatsPerMinute.toInt() }
                ?.filter { it in 30..200 }
                ?: emptyList()

            val avgHr = if (bpms.isNotEmpty()) bpms.average().toInt() else 0
            val minHr = bpms.minOrNull() ?: 0
            val maxHr = bpms.maxOrNull() ?: 0
            val sourcePkg = latest.metadata.dataOrigin.packageName
            val sourceLabel = when {
                sourcePkg.contains("shealth", ignoreCase = true) ||
                    sourcePkg.contains("samsung", ignoreCase = true) -> "Samsung Health"
                else -> sourcePkg.substringAfterLast('.').replaceFirstChar { it.uppercase() }
            }

            SamsungHealthSleepSummary(
                startTimeMs = latest.startTime.toEpochMilli(),
                endTimeMs = latest.endTime.toEpochMilli(),
                totalMinutes = finalTotalMin,
                deepMinutes = (deepSec / 60L).toInt(),
                lightMinutes = (lightSec / 60L).toInt(),
                remMinutes = (remSec / 60L).toInt(),
                awakeMinutes = (awakeSec / 60L).toInt(),
                avgHrBpm = avgHr,
                minHrBpm = minHr,
                maxHrBpm = maxHr,
                sourceName = sourceLabel
            )
        }.getOrNull()
    }
}
