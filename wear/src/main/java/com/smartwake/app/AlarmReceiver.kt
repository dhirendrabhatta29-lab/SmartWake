package com.smartwake.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.smartwake.shared.WakeTriggerReason

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED -> {
                val cfg = AlarmStorage.loadConfig(context)
                if (cfg.enabled) AlarmScheduler.schedule(context, cfg)
            }
            AlarmScheduler.ACTION_START_MONITORING -> {
                val svc = Intent(context, SmartWakeService::class.java)
                ContextCompat.startForegroundService(context, svc)
            }
            AlarmScheduler.ACTION_HARD_DEADLINE -> {
                context.stopService(Intent(context, SmartWakeService::class.java))
                launchRinging(context, WakeTriggerReason.HARD_DEADLINE_FAILSAFE)
            }
            AlarmScheduler.ACTION_SNOOZE_DEADLINE -> {
                launchRinging(context, WakeTriggerReason.SNOOZE_DEADLINE)
            }
        }
    }

    private fun launchRinging(context: Context, reason: WakeTriggerReason) {
        val ringIntent = Intent(context, AlarmRingingActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(AlarmRingingActivity.EXTRA_REASON, reason.name)
        }
        context.startActivity(ringIntent)
    }
}
