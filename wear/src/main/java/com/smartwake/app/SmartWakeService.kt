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
import com.smartwake.shared.WakeSessionLog
import com.smartwake.shared.WakeTriggerReason
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

class SmartWakeService : Service(), SensorEventListener {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var sensorManager: SensorManager
    private lateinit var classifier: LightSleepClassifier
    private var hrSensor: Sensor? = null
    private var hrJob: Job? = null
    private var epochJob: Job? = null
    private val hasTriggered = AtomicBoolean(false)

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

        val rawCalibrationEnd = config.targetEpochMillis - (config.windowMinutes * 60_000L)
        val effectiveCalibrationEnd = if (now >= rawCalibrationEnd) {
            if (config.targetEpochMillis - now > 4 * 60_000L) now + 2 * 60_000L else now
        } else {
            rawCalibrationEnd
        }
        classifier = LightSleepClassifier(config.sensitivity, effectiveCalibrationEnd)

        sensorManager = getSystemService(SensorManager::class.java)
        val accel = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        hrSensor = sensorManager.getDefaultSensor(Sensor.TYPE_HEART_RATE)

        sensorManager.unregisterListener(this)
        // Use 30s hardware FIFO batching for accelerometer so the watch AP can stay in deep sleep
        accel?.let {
            runCatching {
                sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL, 30_000_000)
            }
        }

        // Duty-cycle optical PPG heart rate (15s ON every 60s) instead of continuous 45m LED drain
        hrJob?.cancel()
        hrJob = scope.launch {
            val sensor = hrSensor ?: return@launch
            while (isActive && !hasTriggered.get()) {
                runCatching {
                    sensorManager.registerListener(this@SmartWakeService, sensor, SensorManager.SENSOR_DELAY_NORMAL, 5_000_000)
                }
                delay(15_000L)
                runCatching {
                    sensorManager.unregisterListener(this@SmartWakeService, sensor)
                }
                delay(45_000L)
            }
        }

        val pm = getSystemService(PowerManager::class.java)
        epochJob?.cancel()
        epochJob = scope.launch {
            while (isActive) {
                delay(30_000L)
                val tickLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SmartWake::EpochTick").apply {
                    acquire(2_500L)
                }
                try {
                    runCatching { sensorManager.flush(this@SmartWakeService) }
                    val tickNow = System.currentTimeMillis()
                    if (tickNow >= config.targetEpochMillis) {
                        saveLogAndTrigger(
                            targetMs = config.targetEpochMillis,
                            triggeredMs = tickNow,
                            reason = WakeTriggerReason.HARD_DEADLINE_FAILSAFE
                        )
                        break
                    }
                    val lightSleepFound = classifier.evaluateEpoch(tickNow)
                    if (lightSleepFound) {
                        saveLogAndTrigger(
                            targetMs = config.targetEpochMillis,
                            triggeredMs = tickNow,
                            reason = WakeTriggerReason.LIGHT_SLEEP_DETECTED
                        )
                        break
                    }
                } finally {
                    if (tickLock.isHeld) tickLock.release()
                }
            }
        }

        return START_NOT_STICKY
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
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    override fun onDestroy() {
        isRunning.set(false)
        hrJob?.cancel()
        epochJob?.cancel()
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
        val isRunning = AtomicBoolean(false)

        private const val CHANNEL_ID = "smartwake_monitor"
        private const val NOTIF_ID = 42
    }
}
