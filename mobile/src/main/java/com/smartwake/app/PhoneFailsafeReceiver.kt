package com.smartwake.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import androidx.core.content.ContextCompat

class PhoneFailsafeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pm = context.getSystemService(PowerManager::class.java)
        val wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SmartWake::PhoneReceiverLock").apply {
            acquire(10_000L)
        }
        try {
            when (intent.action) {
                Intent.ACTION_BOOT_COMPLETED,
                Intent.ACTION_MY_PACKAGE_REPLACED,
                Intent.ACTION_TIME_CHANGED,
                Intent.ACTION_TIMEZONE_CHANGED -> {
                    PhoneStorage.loadSyncedConfig(context)?.let {
                        PhoneFailsafeScheduler.syncFromWatchConfig(context, it)
                    }
                }
                PhoneFailsafeScheduler.ACTION_PHONE_FAILSAFE -> {
                    launchPhoneAlarmService(context, isSnooze = false)
                }
                PhoneFailsafeScheduler.ACTION_PHONE_SNOOZE -> {
                    launchPhoneAlarmService(context, isSnooze = true)
                }
            }
        } finally {
            if (wl.isHeld) wl.release()
        }
    }

    private fun launchPhoneAlarmService(context: Context, isSnooze: Boolean) {
        val alarmServiceIntent = Intent(context, PhoneAlarmService::class.java).apply {
            action = PhoneAlarmService.ACTION_START_ALARM
            putExtra(PhoneAlarmService.EXTRA_IS_TEST, false)
            putExtra(PhoneAlarmService.EXTRA_IS_SNOOZE, isSnooze)
        }
        runCatching { ContextCompat.startForegroundService(context, alarmServiceIntent) }
    }
}
