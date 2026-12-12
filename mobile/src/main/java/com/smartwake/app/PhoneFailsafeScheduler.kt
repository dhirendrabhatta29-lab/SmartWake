package com.smartwake.app

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.smartwake.shared.AlarmConfig

object PhoneFailsafeScheduler {
    const val ACTION_PHONE_FAILSAFE = "com.smartwake.app.ACTION_PHONE_FAILSAFE"
    const val ACTION_PHONE_SNOOZE = "com.smartwake.app.ACTION_PHONE_SNOOZE"

    private const val REQ_FAILSAFE = 2001
    private const val REQ_SNOOZE = 2002

    // Ring 60 seconds after the watch's hard deadline if the watch never sent /alarm_fired
    private const val GRACE_DELAY_MS = 60_000L

    fun syncFromWatchConfig(context: Context, config: AlarmConfig) {
        cancelFailsafe(context)
        if (!PhoneStorage.isFailsafeEnabled(context)) return
        if (!config.enabled || config.targetEpochMillis <= System.currentTimeMillis()) return

        val triggerAt = config.targetEpochMillis + GRACE_DELAY_MS
        val am = context.getSystemService(AlarmManager::class.java)
        val pi = pendingIntent(context, ACTION_PHONE_FAILSAFE, REQ_FAILSAFE)
        am.setAlarmClock(AlarmManager.AlarmClockInfo(triggerAt, pi), pi)
    }

    fun scheduleSnooze(context: Context, minutes: Int = 5) {
        val am = context.getSystemService(AlarmManager::class.java)
        val triggerAt = System.currentTimeMillis() + minutes * 60_000L
        val pi = pendingIntent(context, ACTION_PHONE_SNOOZE, REQ_SNOOZE)
        am.setAlarmClock(AlarmManager.AlarmClockInfo(triggerAt, pi), pi)
    }

    fun cancelFailsafe(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java)
        am.cancel(pendingIntent(context, ACTION_PHONE_FAILSAFE, REQ_FAILSAFE))
        am.cancel(pendingIntent(context, ACTION_PHONE_SNOOZE, REQ_SNOOZE))
    }

    private fun pendingIntent(context: Context, action: String, reqCode: Int): PendingIntent {
        val intent = Intent(context, PhoneFailsafeReceiver::class.java).setAction(action)
        return PendingIntent.getBroadcast(
            context,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
