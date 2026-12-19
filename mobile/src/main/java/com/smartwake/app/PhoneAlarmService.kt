package com.smartwake.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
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

class PhoneAlarmService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var mediaPlayer: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var autoStopJob: Job? = null
    private var fadeJob: Job? = null
    private var currentIsTest: Boolean = false

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val qol = PhoneStorage.loadQolSettings(this)
        when (intent?.action) {
            ACTION_SNOOZE -> {
                val isTest = intent.getBooleanExtra(EXTRA_IS_TEST, currentIsTest)
                stopAlarmResources()
                if (!isTest) {
                    PhoneFailsafeScheduler.scheduleSnooze(this, qol.snoozeMinutes)
                }
                _isRinging.value = false
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_DISMISS -> {
                stopAlarmResources()
                _isRinging.value = false
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
        }

        val isTest = intent?.getBooleanExtra(EXTRA_IS_TEST, false) ?: false
        val isSnooze = intent?.getBooleanExtra(EXTRA_IS_SNOOZE, false) ?: false
        currentIsTest = isTest

        createChannel()
        val notification = buildNotification(isTest, isSnooze)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(
                this,
                NOTIF_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            )
        } else {
            startForeground(NOTIF_ID, notification)
        }

        stopAlarmResources()
        val pm = getSystemService(PowerManager::class.java)
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SmartWake::PhoneAlarmLock").apply {
            acquire(6 * 60_000L)
        }

        startSoundAndVibration(qol.gradualVolumeFadeIn)
        _isRinging.value = true

        val alarmIntent = Intent(this, PhoneAlarmActivity::class.java).apply {
            this.flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(PhoneAlarmActivity.EXTRA_IS_TEST, isTest)
            putExtra(PhoneAlarmActivity.EXTRA_IS_SNOOZE, isSnooze)
        }
        runCatching { startActivity(alarmIntent) }

        autoStopJob?.cancel()
        autoStopJob = scope.launch {
            delay(5 * 60_000L)
            stopAlarmResources()
            _isRinging.value = false
            ServiceCompat.stopForeground(this@PhoneAlarmService, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }

        return START_NOT_STICKY
    }

    private fun startSoundAndVibration(gradualFadeIn: Boolean) {
        val customSound = AlarmSoundManager.pickNextSoundForAlarm(this)
        runCatching {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            mediaPlayer = MediaPlayer().apply {
                if (customSound != null) {
                    setDataSource(customSound.absolutePath)
                } else {
                    setDataSource(this@PhoneAlarmService, uri)
                }
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                isLooping = true
                if (gradualFadeIn) setVolume(0.15f, 0.15f)
                prepare()
                start()
            }
            if (gradualFadeIn) {
                fadeJob?.cancel()
                fadeJob = scope.launch {
                    val steps = 25
                    for (i in 1..steps) {
                        delay(1_000L)
                        if (!_isRinging.value) break
                        val vol = 0.15f + (0.85f * i / steps)
                        runCatching { mediaPlayer?.setVolume(vol, vol) }
                    }
                }
            }
        }

        vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            getSystemService(VibratorManager::class.java).defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Vibrator::class.java)
        }
        val effect = VibrationEffect.createWaveform(
            longArrayOf(0, 400, 600, 500, 500),
            intArrayOf(0, 180, 0, 255, 0),
            0
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            vibrator?.vibrate(
                effect,
                VibrationAttributes.Builder().setUsage(VibrationAttributes.USAGE_ALARM).build()
            )
        } else {
            vibrator?.vibrate(effect)
        }
    }

    private fun stopAlarmResources() {
        autoStopJob?.cancel()
        autoStopJob = null
        fadeJob?.cancel()
        fadeJob = null
        runCatching {
            mediaPlayer?.stop()
            mediaPlayer?.release()
        }
        mediaPlayer = null
        vibrator?.cancel()
        vibrator = null
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }

    override fun onDestroy() {
        stopAlarmResources()
        _isRinging.value = false
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        val ch = NotificationChannel(
            CHANNEL_ID,
            "SmartWake Failsafe Alarm",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            setBypassDnd(true)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            enableVibration(false)
            setSound(null, null)
        }
        nm.createNotificationChannel(ch)
    }

    private fun buildNotification(isTest: Boolean, isSnooze: Boolean): Notification {
        val fullScreenIntent = Intent(this, PhoneAlarmActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(PhoneAlarmActivity.EXTRA_IS_TEST, isTest)
            putExtra(PhoneAlarmActivity.EXTRA_IS_SNOOZE, isSnooze)
        }
        val fullScreenPi = PendingIntent.getActivity(
            this,
            REQ_FULL_SCREEN,
            fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val snoozeIntent = Intent(this, PhoneAlarmService::class.java).apply {
            action = ACTION_SNOOZE
            putExtra(EXTRA_IS_TEST, isTest)
        }
        val snoozePi = PendingIntent.getService(
            this,
            REQ_SNOOZE_ACT,
            snoozeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val dismissIntent = Intent(this, PhoneAlarmService::class.java).apply {
            action = ACTION_DISMISS
        }
        val dismissPi = PendingIntent.getService(
            this,
            REQ_DISMISS_ACT,
            dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val text = when {
            isTest -> "Failsafe alarm preview"
            isSnooze -> "Failsafe snooze finished"
            else -> "Watch unreachable • Backup alarm"
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("SmartWake Failsafe")
            .setContentText(text)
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
        const val ACTION_START_ALARM = "com.smartwake.app.ACTION_PHONE_START_ALARM"
        const val ACTION_SNOOZE = "com.smartwake.app.ACTION_PHONE_ALARM_SNOOZE"
        const val ACTION_DISMISS = "com.smartwake.app.ACTION_PHONE_ALARM_DISMISS"
        const val EXTRA_IS_TEST = "extra_is_test"
        const val EXTRA_IS_SNOOZE = "extra_is_snooze"

        private const val CHANNEL_ID = "smartwake_phone_failsafe"
        private const val NOTIF_ID = 104
        private const val REQ_FULL_SCREEN = 4001
        private const val REQ_SNOOZE_ACT = 4002
        private const val REQ_DISMISS_ACT = 4003

        private val _isRinging = MutableStateFlow(false)
        val isRinging: StateFlow<Boolean> = _isRinging.asStateFlow()
    }
}
