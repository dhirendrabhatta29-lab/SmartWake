package com.smartwake.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import androidx.core.content.ContextCompat
import com.smartwake.shared.WakeSessionLog
import com.smartwake.shared.WakeTriggerReason
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.UUID

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pm = context.getSystemService(PowerManager::class.java)
        val wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SmartWake::ReceiverLock").apply {
            acquire(10_000L)
        }
        try {
            when (intent.action) {
                Intent.ACTION_BOOT_COMPLETED,
                Intent.ACTION_MY_PACKAGE_REPLACED -> {
                    val cfg = AlarmStorage.loadConfig(context)
                    if (cfg.enabled) AlarmScheduler.schedule(context, cfg)
                }
                Intent.ACTION_TIME_CHANGED,
                Intent.ACTION_TIMEZONE_CHANGED -> {
                    // Samsung Wear OS fires TIMEZONE_CHANGED repeatedly even when timezone is unchanged.
                    // Only reschedule when the target timestamp actually shifted by > 60s or already passed.
                    val cfg = AlarmStorage.loadConfig(context)
                    if (cfg.enabled) {
                        val expectedMs = AlarmScheduler.computeNextTargetMillis(cfg.hour, cfg.minute)
                        val delta = kotlin.math.abs(expectedMs - cfg.targetEpochMillis)
                        if (cfg.targetEpochMillis <= System.currentTimeMillis() || delta > 60_000L) {
                            AlarmScheduler.schedule(context, cfg)
                        }
                    }
                }
                AlarmScheduler.ACTION_START_MONITORING -> {
                    val svc = Intent(context, SmartWakeService::class.java)
                    runCatching { ContextCompat.startForegroundService(context, svc) }
                }
                AlarmScheduler.ACTION_EPOCH_TICK -> {
                    if (SmartWakeService.isRunning.get()) {
                        val tickIntent = Intent(context, SmartWakeService::class.java).apply {
                            action = SmartWakeService.ACTION_EVALUATE_EPOCH
                        }
                        runCatching { ContextCompat.startForegroundService(context, tickIntent) }
                    } else {
                        AlarmScheduler.cancelEpochTick(context)
                    }
                }
                AlarmScheduler.ACTION_HARD_DEADLINE -> {
                    if (SmartWakeService.isRunning.get()) {
                        val triggerIntent = Intent(context, SmartWakeService::class.java).apply {
                            action = SmartWakeService.ACTION_TRIGGER_DEADLINE
                        }
                        runCatching { ContextCompat.startForegroundService(context, triggerIntent) }
                    } else {
                        val cfg = AlarmStorage.loadConfig(context)
                        val now = System.currentTimeMillis()
                        val log = WakeSessionLog(
                            sessionId = UUID.randomUUID().toString(),
                            targetTimeMs = if (cfg.targetEpochMillis > 0L) cfg.targetEpochMillis else now,
                            triggeredTimeMs = now,
                            triggerReason = WakeTriggerReason.HARD_DEADLINE_FAILSAFE,
                            baselineHrBpm = 0f,
                            baselineMotion = 0f,
                            epochs = emptyList()
                        )
                        AlarmStorage.saveLastLog(context, log)
                        val appContext = context.applicationContext
                        CoroutineScope(Dispatchers.IO).launch {
                            DataLayerSync.syncSessionLog(appContext, log)
                        }
                        startRingingService(context, WakeTriggerReason.HARD_DEADLINE_FAILSAFE)
                    }
                }
                AlarmScheduler.ACTION_SNOOZE_DEADLINE -> {
                    startRingingService(context, WakeTriggerReason.SNOOZE_DEADLINE)
                }
            }
        } finally {
            if (wl.isHeld) wl.release()
        }
    }

    private fun startRingingService(context: Context, reason: WakeTriggerReason) {
        val ringServiceIntent = Intent(context, AlarmRingingService::class.java).apply {
            action = AlarmRingingService.ACTION_START_RINGING
            putExtra(AlarmRingingService.EXTRA_REASON, reason.name)
            putExtra(AlarmRingingService.EXTRA_IS_TEST, false)
        }
        runCatching { ContextCompat.startForegroundService(context, ringServiceIntent) }
    }
}
