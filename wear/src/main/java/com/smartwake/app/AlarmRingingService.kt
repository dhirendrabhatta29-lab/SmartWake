package com.smartwake.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.Vibrator
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.smartwake.shared.WakeTriggerReason
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class AlarmRingingService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var vibrator: Vibrator? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var autoStopJob: Job? = null
    private var currentIsTest: Boolean = false

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_SNOOZE -> {
                val isTest = intent.getBooleanExtra(EXTRA_IS_TEST, currentIsTest)
                stopRingingResources()
                if (!isTest) {
                    AlarmScheduler.scheduleSnooze(this, 5)
                }
                _isRinging.value = false
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_DISMISS -> {
                val isTest = intent.getBooleanExtra(EXTRA_IS_TEST, currentIsTest)
                stopRingingResources()
                _isRinging.value = false
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                if (!isTest) {
                    val current = AlarmStorage.loadConfig(this)
                    if (current.enabled) {
                        val next = AlarmScheduler.schedule(this, current)
                        scope.launch {
                            withTimeoutOrNull(3_000L) {
                                DataLayerSync.syncAlarmConfig(this@AlarmRingingService, next)
                            }
                            stopSelf()
                        }
                        return START_NOT_STICKY
                    }
                }
                stopSelf()
                return START_NOT_STICKY
            }
        }

        val reasonName = intent?.getStringExtra(EXTRA_REASON) ?: WakeTriggerReason.HARD_DEADLINE_FAILSAFE.name
        val isTest = intent?.getBooleanExtra(EXTRA_IS_TEST, false) ?: false
        currentIsTest = isTest

        createChannel()
        val notification = buildNotification(reasonName, isTest)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceCompat.startForeground(
                this,
                NOTIF_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIF_ID, notification)
        }

        stopRingingResources()
        val pm = getSystemService(PowerManager::class.java)
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SmartWake::AlarmRingingLock").apply {
            acquire(6 * 60_000L)
        }

        val cfg = AlarmStorage.loadConfig(this)
        vibrator = HapticPatterns.startAlarmVibration(
            this,
            cfg.vibrationPattern,
            cfg.vibrationIntensity
        )
        _isRinging.value = true

        if (!isTest) {
            scope.launch {
                DataLayerSync.notifyAlarmFired(this@AlarmRingingService, System.currentTimeMillis())
            }
        }

        val ringIntent = Intent(this, AlarmRingingActivity::class.java).apply {
            this.flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(AlarmRingingActivity.EXTRA_REASON, reasonName)
            putExtra(AlarmRingingActivity.EXTRA_IS_TEST, isTest)
        }
        runCatching { startActivity(ringIntent) }

        autoStopJob?.cancel()
        autoStopJob = scope.launch {
            delay(5 * 60_000L)
            stopRingingResources()
            _isRinging.value = false
            ServiceCompat.stopForeground(this@AlarmRingingService, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }

        return START_NOT_STICKY
    }

    private fun stopRingingResources() {
        autoStopJob?.cancel()
        autoStopJob = null
        vibrator?.cancel()
        vibrator = null
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }

    override fun onDestroy() {
        stopRingingResources()
        _isRinging.value = false
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        val ch = NotificationChannel(
            CHANNEL_ID,
            "SmartWake Alarm",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            setBypassDnd(true)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            enableVibration(false)
            setSound(null, null)
        }
        nm.createNotificationChannel(ch)
    }

    private fun buildNotification(reasonName: String, isTest: Boolean): Notification {
        val fullScreenIntent = Intent(this, AlarmRingingActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(AlarmRingingActivity.EXTRA_REASON, reasonName)
            putExtra(AlarmRingingActivity.EXTRA_IS_TEST, isTest)
        }
        val fullScreenPi = PendingIntent.getActivity(
            this,
            REQ_FULL_SCREEN,
            fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val snoozeIntent = Intent(this, AlarmRingingService::class.java).apply {
            action = ACTION_SNOOZE
            putExtra(EXTRA_IS_TEST, isTest)
        }
        val snoozePi = PendingIntent.getService(
            this,
            REQ_SNOOZE_ACT,
            snoozeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val dismissIntent = Intent(this, AlarmRingingService::class.java).apply {
            action = ACTION_DISMISS
            putExtra(EXTRA_IS_TEST, isTest)
        }
        val dismissPi = PendingIntent.getService(
            this,
            REQ_DISMISS_ACT,
            dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val reason = runCatching { WakeTriggerReason.valueOf(reasonName) }.getOrNull()
        val contentText = when {
            isTest -> "Alarm preview"
            reason == WakeTriggerReason.LIGHT_SLEEP_DETECTED -> "Light sleep detected"
            reason == WakeTriggerReason.SNOOZE_DEADLINE -> "Snooze finished"
            else -> "Wake time"
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("SmartWake Alarm")
            .setContentText(contentText)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setFullScreenIntent(fullScreenPi, true)
            .setContentIntent(fullScreenPi)
            .addAction(0, "Snooze 5m", snoozePi)
            .addAction(0, "Dismiss", dismissPi)
            .build()
    }

    companion object {
        const val ACTION_START_RINGING = "com.smartwake.app.ACTION_START_RINGING"
        const val ACTION_SNOOZE = "com.smartwake.app.ACTION_SNOOZE"
        const val ACTION_DISMISS = "com.smartwake.app.ACTION_DISMISS"
        const val EXTRA_REASON = "extra_reason"
        const val EXTRA_IS_TEST = "extra_is_test"

        private const val CHANNEL_ID = "smartwake_alarm_ringing"
        private const val NOTIF_ID = 43
        private const val REQ_FULL_SCREEN = 3001
        private const val REQ_SNOOZE_ACT = 3002
        private const val REQ_DISMISS_ACT = 3003

        private val _isRinging = MutableStateFlow(false)
        val isRinging: StateFlow<Boolean> = _isRinging.asStateFlow()
    }
}
