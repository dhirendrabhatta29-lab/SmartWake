package com.smartwake.app

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import com.smartwake.shared.AlarmConfig
import java.util.Calendar

object AlarmScheduler {
    const val ACTION_START_MONITORING = "com.smartwake.app.ACTION_START_MONITORING"
    const val ACTION_HARD_DEADLINE = "com.smartwake.app.ACTION_HARD_DEADLINE"
    const val ACTION_SNOOZE_DEADLINE = "com.smartwake.app.ACTION_SNOOZE_DEADLINE"
    const val ACTION_EPOCH_TICK = "com.smartwake.app.ACTION_EPOCH_TICK"

    private const val REQ_MONITOR = 1001
    private const val REQ_DEADLINE = 1002
    private const val REQ_SNOOZE = 1003
    private const val REQ_EPOCH_TICK = 1004
    const val CALIBRATION_MINUTES = 10

    fun computeNextTargetMillis(hour: Int, minute: Int, forceTomorrow: Boolean = false): Long {
        val now = Calendar.getInstance()
        val target = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (forceTomorrow || timeInMillis <= now.timeInMillis) {
                add(Calendar.DAY_OF_YEAR, 1)
            }
        }
        return target.timeInMillis
    }

    fun schedule(context: Context, config: AlarmConfig, forceTomorrow: Boolean = false): AlarmConfig {
        cancelAll(context)
        if (!config.enabled) return config

        val targetMs = computeNextTargetMillis(config.hour, config.minute, forceTomorrow)
        val updated = config.copy(targetEpochMillis = targetMs)
        AlarmStorage.saveConfig(context, updated)

        val am = context.getSystemService(AlarmManager::class.java)
        val now = System.currentTimeMillis()
        val monitorLeadMs = (updated.windowMinutes + CALIBRATION_MINUTES) * 60_000L
        val monitorStartMs = (targetMs - monitorLeadMs).coerceAtLeast(now + 2_000L)

        val monitorPi = pendingIntent(context, ACTION_START_MONITORING, REQ_MONITOR)
        scheduleExactOrAlarmClock(am, context, monitorStartMs, monitorPi)

        val deadlinePi = pendingIntent(context, ACTION_HARD_DEADLINE, REQ_DEADLINE)
        scheduleExactOrAlarmClock(am, context, targetMs, deadlinePi)

        return updated
    }

    fun scheduleSnooze(context: Context, minutes: Int = 5) {
        val am = context.getSystemService(AlarmManager::class.java)
        val triggerAt = System.currentTimeMillis() + minutes * 60_000L
        val pi = pendingIntent(context, ACTION_SNOOZE_DEADLINE, REQ_SNOOZE)
        scheduleExactOrAlarmClock(am, context, triggerAt, pi)
    }

    fun canScheduleExact(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val am = context.getSystemService(AlarmManager::class.java)
        return am.canScheduleExactAlarms()
    }

    private fun scheduleExactOrAlarmClock(
        am: AlarmManager,
        context: Context,
        triggerAtMs: Long,
        operation: PendingIntent
    ) {
        val showIntent = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        runCatching {
            if (canScheduleExact(context)) {
                am.setAlarmClock(AlarmManager.AlarmClockInfo(triggerAtMs, showIntent), operation)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, operation)
            }
        }.onFailure {
            runCatching { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, operation) }
        }
    }

    fun cancelAll(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java)
        am.cancel(pendingIntent(context, ACTION_START_MONITORING, REQ_MONITOR))
        am.cancel(pendingIntent(context, ACTION_HARD_DEADLINE, REQ_DEADLINE))
        am.cancel(pendingIntent(context, ACTION_SNOOZE_DEADLINE, REQ_SNOOZE))
        cancelEpochTick(context)
    }

    fun scheduleNextEpochTick(context: Context, delayMs: Long = 30_000L) {
        val am = context.getSystemService(AlarmManager::class.java)
        val pi = pendingIntent(context, ACTION_EPOCH_TICK, REQ_EPOCH_TICK)
        val triggerAt = SystemClock.elapsedRealtime() + delayMs
        runCatching {
            if (canScheduleExact(context)) {
                am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pi)
            }
        }.onFailure {
            runCatching { am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pi) }
        }
    }

    fun cancelEpochTick(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java)
        am.cancel(pendingIntent(context, ACTION_EPOCH_TICK, REQ_EPOCH_TICK))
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
