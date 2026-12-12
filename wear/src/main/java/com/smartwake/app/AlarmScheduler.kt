package com.smartwake.app

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.smartwake.shared.AlarmConfig
import java.util.Calendar

object AlarmScheduler {
    const val ACTION_START_MONITORING = "com.smartwake.app.ACTION_START_MONITORING"
    const val ACTION_HARD_DEADLINE = "com.smartwake.app.ACTION_HARD_DEADLINE"
    const val ACTION_SNOOZE_DEADLINE = "com.smartwake.app.ACTION_SNOOZE_DEADLINE"

    private const val REQ_MONITOR = 1001
    private const val REQ_DEADLINE = 1002
    private const val REQ_SNOOZE = 1003
    const val CALIBRATION_MINUTES = 15

    fun computeNextTargetMillis(hour: Int, minute: Int): Long {
        val now = Calendar.getInstance()
        val target = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= now.timeInMillis) {
                add(Calendar.DAY_OF_YEAR, 1)
            }
        }
        return target.timeInMillis
    }

    fun schedule(context: Context, config: AlarmConfig): AlarmConfig {
        cancelAll(context)
        if (!config.enabled) return config

        val targetMs = computeNextTargetMillis(config.hour, config.minute)
        val updated = config.copy(targetEpochMillis = targetMs)
        AlarmStorage.saveConfig(context, updated)

        val am = context.getSystemService(AlarmManager::class.java)
        val now = System.currentTimeMillis()
        val monitorLeadMs = (updated.windowMinutes + CALIBRATION_MINUTES) * 60_000L
        val monitorStartMs = (targetMs - monitorLeadMs).coerceAtLeast(now + 2_000L)

        val monitorPi = pendingIntent(context, ACTION_START_MONITORING, REQ_MONITOR)
        am.setAlarmClock(AlarmManager.AlarmClockInfo(monitorStartMs, monitorPi), monitorPi)

        val deadlinePi = pendingIntent(context, ACTION_HARD_DEADLINE, REQ_DEADLINE)
        am.setAlarmClock(AlarmManager.AlarmClockInfo(targetMs, deadlinePi), deadlinePi)

        return updated
    }

    fun scheduleSnooze(context: Context, minutes: Int = 5) {
        val am = context.getSystemService(AlarmManager::class.java)
        val triggerAt = System.currentTimeMillis() + minutes * 60_000L
        val pi = pendingIntent(context, ACTION_SNOOZE_DEADLINE, REQ_SNOOZE)
        am.setAlarmClock(AlarmManager.AlarmClockInfo(triggerAt, pi), pi)
    }

    fun cancelAll(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java)
        am.cancel(pendingIntent(context, ACTION_START_MONITORING, REQ_MONITOR))
        am.cancel(pendingIntent(context, ACTION_HARD_DEADLINE, REQ_DEADLINE))
        am.cancel(pendingIntent(context, ACTION_SNOOZE_DEADLINE, REQ_SNOOZE))
    }

    private fun pendingIntent(context: Context, action: String, reqCode: Int): PendingIntent {
        val intent = Intent(context, AlarmReceiver::class.java).setAction(action)
        return PendingIntent.getBroadcast(
            context,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
