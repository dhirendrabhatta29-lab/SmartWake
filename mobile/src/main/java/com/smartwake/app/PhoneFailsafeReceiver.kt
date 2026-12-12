package com.smartwake.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class PhoneFailsafeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED -> {
                PhoneStorage.loadSyncedConfig(context)?.let {
                    PhoneFailsafeScheduler.syncFromWatchConfig(context, it)
                }
            }
            PhoneFailsafeScheduler.ACTION_PHONE_FAILSAFE -> {
                launchPhoneAlarm(context, isSnooze = false)
            }
            PhoneFailsafeScheduler.ACTION_PHONE_SNOOZE -> {
                launchPhoneAlarm(context, isSnooze = true)
            }
        }
    }

    private fun launchPhoneAlarm(context: Context, isSnooze: Boolean) {
        val alarmIntent = Intent(context, PhoneAlarmActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(PhoneAlarmActivity.EXTRA_IS_SNOOZE, isSnooze)
        }
        context.startActivity(alarmIntent)
    }
}
