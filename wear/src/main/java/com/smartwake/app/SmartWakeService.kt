package com.smartwake.app

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.smartwake.shared.AlarmConfig
import com.smartwake.shared.WakeSessionLog
import com.smartwake.shared.WakeTriggerReason
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

class SmartWakeService : Service(), SensorEventListener {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var sensorManager: SensorManager
    private lateinit var classifier: LightSleepClassifier
    private var activeConfig: AlarmConfig? = null
    private val hasTriggered = AtomicBoolean(false)
    private val evaluating = AtomicBoolean(false)
    @Volatile
    private var lastEvalMs: Long = 0L

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        isRunning.set(true)
        createChannel()
        startMonitoringForeground()

        val config = AlarmStorage.loadConfig(this)
        val now = System.currentTimeMillis()

        if (intent?.action == ACTION_TRIGGER_DEADLINE) {
            if (!::classifier.isInitialized) {
                classifier = LightSleepClassifier(config.sensitivity, now)
            }
            scope.launch {
                saveLogAndTrigger(
                    targetMs = config.targetEpochMillis,
                    triggeredMs = now,
                    reason = WakeTriggerReason.HARD_DEADLINE_FAILSAFE
                )
            }
            return START_NOT_STICKY
        }

        if (intent?.action == ACTION_EVALUATE_EPOCH && ::classifier.isInitialized && activeConfig != null) {
            scope.launch { runEpochEvaluation() }
            return START_NOT_STICKY
        }

        if (!config.enabled || config.targetEpochMillis <= 0L) {
            stopSelf()
            return START_NOT_STICKY
        }

        if (now >= config.targetEpochMillis) {
            classifier = LightSleepClassifier(config.sensitivity, now)
            scope.launch {
                saveLogAndTrigger(
                    targetMs = config.targetEpochMillis,
                    triggeredMs = now,
                    reason = WakeTriggerReason.HARD_DEADLINE_FAILSAFE
                )
            }
            return START_NOT_STICKY
        }

        activeConfig = config
        lastEvalMs = now
        val rawCalibrationEnd = config.targetEpochMillis - (config.windowMinutes * 60_000L)
        val effectiveCalibrationEnd = if (now >= rawCalibrationEnd) {
            if (config.targetEpochMillis - now > 4 * 60_000L) now + 2 * 60_000L else now
        } else {
            rawCalibrationEnd
        }
        classifier = LightSleepClassifier(config.sensitivity, effectiveCalibrationEnd)

        sensorManager = getSystemService(SensorManager::class.java)
        val accel = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val hr = sensorManager.getDefaultSensor(Sensor.TYPE_HEART_RATE)

        sensorManager.unregisterListener(this)
        // Use 30s hardware FIFO batching so the watch CPU sleeps between AlarmManager epoch ticks
        accel?.let {
            runCatching {
                sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL, 30_000_000)
            }
        }
        hr?.let {
            runCatching {
                sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL, 30_000_000)
            }
        }

        AlarmScheduler.scheduleNextEpochTick(this, EPOCH_INTERVAL_MS)
        return START_NOT_STICKY
    }

    private suspend fun runEpochEvaluation() {
        val cfg = activeConfig ?: return
        if (hasTriggered.get() || !evaluating.compareAndSet(false, true)) return

        val pm = getSystemService(PowerManager::class.java)
        val tickLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SmartWake::EpochTick").apply {
            acquire(2_500L)
        }
        try {
            if (::sensorManager.isInitialized) {
                runCatching { sensorManager.flush(this) }
            }
            val tickNow = System.currentTimeMillis()
            lastEvalMs = tickNow

            if (tickNow >= cfg.targetEpochMillis) {
                saveLogAndTrigger(
                    targetMs = cfg.targetEpochMillis,
                    triggeredMs = tickNow,
                    reason = WakeTriggerReason.HARD_DEADLINE_FAILSAFE
                )
                return
            }

            val lightSleepFound = classifier.evaluateEpoch(tickNow)
            if (lightSleepFound) {
                saveLogAndTrigger(
                    targetMs = cfg.targetEpochMillis,
                    triggeredMs = tickNow,
                    reason = WakeTriggerReason.LIGHT_SLEEP_DETECTED
                )
                return
            }

            val remainingMs = (cfg.targetEpochMillis - tickNow).coerceAtLeast(1_000L)
            val nextDelay = minOf(EPOCH_INTERVAL_MS, remainingMs)
            AlarmScheduler.scheduleNextEpochTick(this, nextDelay)
        } finally {
            evaluating.set(false)
            if (tickLock.isHeld) tickLock.release()
        }
    }

    private fun startMonitoringForeground() {
        val notification = buildNotification()
        val hasBodySensors = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.BODY_SENSORS
        ) == PackageManager.PERMISSION_GRANTED
        val hasActivityRec = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACTIVITY_RECOGNITION
        ) == PackageManager.PERMISSION_GRANTED

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val fgsType = if (hasBodySensors || hasActivityRec) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            }
            ServiceCompat.startForeground(this, NOTIF_ID, notification, fgsType)
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    private suspend fun saveLogAndTrigger(
        targetMs: Long,
        triggeredMs: Long,
        reason: WakeTriggerReason
    ) {
        if (!hasTriggered.compareAndSet(false, true)) return

        val counts = classifier.stageCounts()
        val log = WakeSessionLog(
            sessionId = UUID.randomUUID().toString(),
            targetTimeMs = targetMs,
            triggeredTimeMs = triggeredMs,
            triggerReason = reason,
            baselineHrBpm = classifier.baselineHrBpm,
            baselineMotion = classifier.baselineMotion,
            epochs = classifier.snapshotHistory(),
            sleepDetectedAtMs = classifier.sleepDetectedAtMs,
            stillnessMinutes = classifier.maxStillnessMinutes,
            deepEpochs = counts.deep,
            lightEpochs = counts.light,
            remEpochs = counts.rem,
            awakeEpochs = counts.awake,
            wasDismissedByUser = false
        )
        AlarmStorage.saveLastLog(this, log)
        AlarmScheduler.cancelAll(this)

        val ringServiceIntent = Intent(this, AlarmRingingService::class.java).apply {
            action = AlarmRingingService.ACTION_START_RINGING
            putExtra(AlarmRingingService.EXTRA_REASON, reason.name)
            putExtra(AlarmRingingService.EXTRA_IS_TEST, false)
        }
        ContextCompat.startForegroundService(this, ringServiceIntent)

        withTimeoutOrNull(4_000L) {
            DataLayerSync.syncSessionLog(this@SmartWakeService, log)
        }

        stopSelf()
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (!::classifier.isInitialized) return
        when (event.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> classifier.onAccelerometer(event.values[0], event.values[1], event.values[2])
            Sensor.TYPE_HEART_RATE -> if (event.values.isNotEmpty()) classifier.onHeartRate(event.values[0])
        }
        val now = System.currentTimeMillis()
        if (!hasTriggered.get() && now - lastEvalMs >= EPOCH_INTERVAL_MS + 2_000L) {
            scope.launch { runEpochEvaluation() }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    override fun onDestroy() {
        isRunning.set(false)
        AlarmScheduler.cancelEpochTick(this)
        if (::sensorManager.isInitialized) sensorManager.unregisterListener(this)
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        val ch = NotificationChannel(CHANNEL_ID, "SmartWake Monitor", NotificationManager.IMPORTANCE_LOW)
        nm.createNotificationChannel(ch)
    }

    private fun buildNotification(): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("SmartWake Active")
            .setContentText("Monitoring for light sleep...")
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setOngoing(true)
            .build()

    companion object {
        const val ACTION_TRIGGER_DEADLINE = "com.smartwake.app.ACTION_TRIGGER_DEADLINE"
        const val ACTION_EVALUATE_EPOCH = "com.smartwake.app.ACTION_EVALUATE_EPOCH"
        val isRunning = AtomicBoolean(false)

        private const val EPOCH_INTERVAL_MS = 30_000L
        private const val CHANNEL_ID = "smartwake_monitor"
        private const val NOTIF_ID = 42
    }
}
