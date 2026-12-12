package com.smartwake.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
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
import java.util.UUID

class SmartWakeService : Service(), SensorEventListener {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var sensorManager: SensorManager
    private lateinit var classifier: LightSleepClassifier
    private var wakeLock: PowerManager.WakeLock? = null
    private var epochJob: Job? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        createChannel()
        startForeground(NOTIF_ID, buildNotification())

        val config = AlarmStorage.loadConfig(this)
        val calibrationEndMs = config.targetEpochMillis - (config.windowMinutes * 60_000L)
        classifier = LightSleepClassifier(config.sensitivity, calibrationEndMs)

        val pm = getSystemService(PowerManager::class.java)
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SmartWake::MonitorLock").apply {
            acquire((config.windowMinutes + AlarmScheduler.CALIBRATION_MINUTES + 5) * 60_000L)
        }

        sensorManager = getSystemService(SensorManager::class.java)
        val accel = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val hr = sensorManager.getDefaultSensor(Sensor.TYPE_HEART_RATE)

        accel?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL, 5_000_000)
        }
        hr?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL, 5_000_000)
        }

        epochJob?.cancel()
        epochJob = scope.launch {
            while (isActive) {
                delay(30_000L)
                val now = System.currentTimeMillis()
                val lightSleepFound = classifier.evaluateEpoch(now)
                if (lightSleepFound) {
                    saveLogAndTrigger(config.targetEpochMillis, now, WakeTriggerReason.LIGHT_SLEEP_DETECTED)
                    break
                }
            }
        }

        return START_NOT_STICKY
    }

    private suspend fun saveLogAndTrigger(
        targetMs: Long,
        triggeredMs: Long,
        reason: WakeTriggerReason
    ) {
        val log = WakeSessionLog(
            sessionId = UUID.randomUUID().toString(),
            targetTimeMs = targetMs,
            triggeredTimeMs = triggeredMs,
            triggerReason = reason,
            baselineHrBpm = classifier.baselineHrBpm,
            baselineMotion = classifier.baselineMotion,
            epochs = classifier.history.toList()
        )
        AlarmStorage.saveLastLog(this, log)
        DataLayerSync.syncSessionLog(this, log)

        AlarmScheduler.cancelAll(this)
        val ringIntent = Intent(this, AlarmRingingActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(AlarmRingingActivity.EXTRA_REASON, reason.name)
        }
        startActivity(ringIntent)
        stopSelf()
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> classifier.onAccelerometer(event.values[0], event.values[1], event.values[2])
            Sensor.TYPE_HEART_RATE -> if (event.values.isNotEmpty()) classifier.onHeartRate(event.values[0])
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    override fun onDestroy() {
        epochJob?.cancel()
        if (::sensorManager.isInitialized) sensorManager.unregisterListener(this)
        wakeLock?.let { if (it.isHeld) it.release() }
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
            .setContentText("Monitoring for light sleep…")
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setOngoing(true)
            .build()

    companion object {
        private const val CHANNEL_ID = "smartwake_monitor"
        private const val NOTIF_ID = 42
    }
}
