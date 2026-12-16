package com.smartwake.app

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.format.DateFormat
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.Wearable
import com.smartwake.shared.DataLayerPaths
import kotlinx.serialization.json.Json
import com.smartwake.shared.AlarmConfig
import com.smartwake.shared.WakeSessionLog
import com.smartwake.shared.WakeTriggerReason
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme {
                SmartWakeCompanionScreen()
            }
        }
    }
}

private object PhonePalette {
    val Obsidian = Color(0xFF04070D)
    val GlassTop = Color(0x22FFFFFF)
    val GlassBottom = Color(0x0EFFFFFF)
    val BorderTop = Color(0x3DFFFFFF)
    val BorderBottom = Color(0x0DFFFFFF)

    val AuroraTeal = Color(0xFF5EEAD4)
    val AuroraCyan = Color(0xFF38BDF8)
    val DawnAmber = Color(0xFFFCD34D)
    val DawnWarm = Color(0xFFF59E0B)
    val Lavender = Color(0xFFC4B5FD)

    val TextPrimary = Color(0xFFF8FAFC)
    val TextSecondary = Color(0xFF94A3B8)
    val TextMuted = Color(0xFF64748B)
}

@Composable
private fun SmartWakeCompanionScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var syncedConfig by remember { mutableStateOf(PhoneStorage.loadSyncedConfig(context)) }
    var logs by remember { mutableStateOf(PhoneStorage.loadSessionLogs(context)) }
    var selectedLogId by remember { mutableStateOf(logs.firstOrNull()?.sessionId) }
    var failsafeEnabled by remember { mutableStateOf(PhoneStorage.isFailsafeEnabled(context)) }
    var watchNodeName by remember { mutableStateOf<String?>(null) }
    var permRefreshTick by remember { mutableStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permRefreshTick++ }

    fun refreshState() {
        syncedConfig = PhoneStorage.loadSyncedConfig(context)
        logs = PhoneStorage.loadSessionLogs(context)
        if (selectedLogId == null || logs.none { it.sessionId == selectedLogId }) {
            selectedLogId = logs.firstOrNull()?.sessionId
        }
        scope.launch {
            runCatching {
                val nodes = Wearable.getNodeClient(context).connectedNodes.await()
                watchNodeName = nodes.firstOrNull()?.displayName
            }
            runCatching {
                val parser = Json { ignoreUnknownKeys = true }
                val buffer = Wearable.getDataClient(context).dataItems.await()
                try {
                    for (item in buffer) {
                        val path = item.uri.path ?: continue
                        val payload = DataMapItem.fromDataItem(item)
                            .dataMap
                            .getString(DataLayerPaths.KEY_JSON) ?: continue
                        when (path) {
                            DataLayerPaths.ALARM_CONFIG -> {
                                runCatching { parser.decodeFromString<AlarmConfig>(payload) }
                                    .onSuccess { cfg ->
                                        PhoneStorage.saveSyncedConfig(context, cfg)
                                        PhoneFailsafeScheduler.syncFromWatchConfig(context, cfg)
                                    }
                            }
                            DataLayerPaths.SESSION_LOG -> {
                                runCatching { parser.decodeFromString<WakeSessionLog>(payload) }
                                    .onSuccess { log ->
                                        PhoneStorage.appendSessionLog(context, log)
                                    }
                            }
                        }
                    }
                } finally {
                    buffer.release()
                }
                syncedConfig = PhoneStorage.loadSyncedConfig(context)
                logs = PhoneStorage.loadSessionLogs(context)
                if (selectedLogId == null || logs.none { it.sessionId == selectedLogId }) {
                    selectedLogId = logs.firstOrNull()?.sessionId
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
        }
        refreshState()
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                permRefreshTick++
                refreshState()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val missingPermissions = remember(permRefreshTick) {
        buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                add("Notifications")
            }
            if (!PhoneFailsafeScheduler.canScheduleExact(context)) {
                add("Exact Alarms")
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val nm = context.getSystemService(NotificationManager::class.java)
                if (!nm.canUseFullScreenIntent()) {
                    add("Full-Screen Alarm")
                }
            }
        }
    }

    val selectedLog = logs.firstOrNull { it.sessionId == selectedLogId } ?: logs.firstOrNull()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(PhonePalette.Obsidian)
    ) {
        // Layered GPU-blurred ambient mesh orbs for Liquid Glass depth
        AmbientBlurBackdrop(alarmActive = syncedConfig?.enabled == true)

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item(key = "header") {
                CompanionHeader(
                    watchName = watchNodeName,
                    onRefresh = ::refreshState
                )
            }

            item(key = "watch_status") {
                WatchAlarmHeroCard(config = syncedConfig)
            }

            if (missingPermissions.isNotEmpty()) {
                item(key = "perm_readiness") {
                    PermissionReadinessCard(
                        missing = missingPermissions,
                        onOpenSettings = {
                            val nm = context.getSystemService(NotificationManager::class.java)
                            val settingsIntent = when {
                                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED -> {
                                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                    }
                                }
                                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                                    !PhoneFailsafeScheduler.canScheduleExact(context) -> {
                                    Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                                        data = Uri.parse("package:${context.packageName}")
                                    }
                                }
                                Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                                    !nm.canUseFullScreenIntent() -> {
                                    Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT).apply {
                                        data = Uri.parse("package:${context.packageName}")
                                    }
                                }
                                else -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                    data = Uri.parse("package:${context.packageName}")
                                }
                            }
                            runCatching { context.startActivity(settingsIntent) }
                        }
                    )
                }
            }

            item(key = "failsafe") {
                DeadWatchFailsafeCard(
                    enabled = failsafeEnabled,
                    syncedConfig = syncedConfig,
                    onToggle = { checked ->
                        failsafeEnabled = checked
                        PhoneStorage.setFailsafeEnabled(context, checked)
                        if (checked) {
                            syncedConfig?.let { PhoneFailsafeScheduler.syncFromWatchConfig(context, it) }
                        } else {
                            PhoneFailsafeScheduler.cancelFailsafe(context)
                        }
                    },
                    onTestFailsafe = {
                        val intent = Intent(context, PhoneAlarmService::class.java).apply {
                            action = PhoneAlarmService.ACTION_START_ALARM
                            putExtra(PhoneAlarmService.EXTRA_IS_TEST, true)
                        }
                        ContextCompat.startForegroundService(context, intent)
                    }
                )
            }

            item(key = "telemetry_section") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Wake Telemetry",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = PhonePalette.TextPrimary
                    )

                }
            }

            item(key = "chart_card") {
                if (selectedLog == null) {
                    EmptyLogsGlassCard(
                        onLoadSample = {
                            val demo = PhoneStorage.createDemoSessionLog()
                            PhoneStorage.appendSessionLog(context, demo)
                            refreshState()
                            selectedLogId = demo.sessionId
                        }
                    )
                } else {
                    SleepWindowTelemetryCard(log = selectedLog)
                }
            }

            if (logs.isNotEmpty()) {
                item(key = "history_title") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Recent Mornings",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = PhonePalette.TextPrimary
                        )
                        if (logs.any { it.sessionId.startsWith("sample-") }) {
                            Text(
                                text = "Clear Sample",
                                fontSize = 11.sp,
                                color = PhonePalette.TextMuted,
                                modifier = Modifier
                                    .clickable {
                                        PhoneStorage.clearSampleLogs(context)
                                        refreshState()
                                    }
                                    .padding(4.dp)
                            )
                        }
                    }
                }

                items(logs, key = { it.sessionId }) { log ->
                    SessionHistoryRow(
                        log = log,
                        selected = log.sessionId == selectedLog?.sessionId,
                        onClick = { selectedLogId = log.sessionId }
                    )
                }
            }
        }
    }
}

@Composable
private fun AmbientBlurBackdrop(alarmActive: Boolean) {
    val primaryOrb by animateColorAsState(
        targetValue = if (alarmActive) PhonePalette.AuroraTeal else PhonePalette.AuroraCyan,
        animationSpec = tween(700),
        label = "orbColor"
    )
    Canvas(modifier = Modifier.fillMaxSize()) {
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(primaryOrb.copy(alpha = 0.26f), Color.Transparent),
                center = Offset(size.width * 0.15f, size.height * 0.08f),
                radius = size.width * 0.85f
            ),
            radius = size.width * 0.85f,
            center = Offset(size.width * 0.15f, size.height * 0.08f)
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(PhonePalette.DawnWarm.copy(alpha = 0.18f), Color.Transparent),
                center = Offset(size.width * 0.92f, size.height * 0.42f),
                radius = size.width * 0.78f
            ),
            radius = size.width * 0.78f,
            center = Offset(size.width * 0.92f, size.height * 0.42f)
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(PhonePalette.Lavender.copy(alpha = 0.17f), Color.Transparent),
                center = Offset(size.width * 0.18f, size.height * 0.86f),
                radius = size.width * 0.82f
            ),
            radius = size.width * 0.82f,
            center = Offset(size.width * 0.18f, size.height * 0.86f)
        )
    }
}

@Composable
private fun CompanionHeader(
    watchName: String?,
    onRefresh: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column {
            Text(
                text = "SmartWake",
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                color = PhonePalette.TextPrimary,
                letterSpacing = (-0.5).sp
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 2.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .background(
                            if (watchName != null) PhonePalette.AuroraTeal else PhonePalette.TextMuted,
                            CircleShape
                        )
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = watchName ?: "Waiting for watch sync",
                    fontSize = 12.sp,
                    color = PhonePalette.TextSecondary
                )
            }
        }

        GlassCard(
            shape = RoundedCornerShape(50),
            onClick = onRefresh
        ) {
            Text(
                text = "Sync",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = PhonePalette.TextPrimary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }
    }
}

@Composable
private fun PermissionReadinessCard(
    missing: List<String>,
    onOpenSettings: () -> Unit
) {
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        accentColor = PhonePalette.DawnWarm
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Alarm Permissions Needed",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = PhonePalette.DawnAmber
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "Grant ${missing.joinToString(", ")} so backup alarms wake the screen reliably.",
                    fontSize = 12.sp,
                    color = PhonePalette.TextSecondary
                )
            }
            Spacer(Modifier.width(12.dp))
            Text(
                text = "Fix",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = PhonePalette.Obsidian,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(PhonePalette.DawnAmber)
                    .clickable(onClick = onOpenSettings)
                    .padding(horizontal = 14.dp, vertical = 7.dp)
            )
        }
    }
}

@Composable
private fun WatchAlarmHeroCard(config: AlarmConfig?) {
    val context = LocalContext.current
    val isArmed = config?.enabled == true

    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        accentColor = if (isArmed) PhonePalette.AuroraTeal else null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "NEXT WATCH ALARM",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.2.sp,
                    color = PhonePalette.TextSecondary
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(
                            if (isArmed) PhonePalette.AuroraTeal.copy(alpha = 0.20f)
                            else Color(0x18FFFFFF)
                        )
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = if (isArmed) "Active" else if (config == null) "Not Synced" else "Off",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isArmed) PhonePalette.AuroraTeal else PhonePalette.TextSecondary
                    )
                }
            }

            if (config == null) {
                Text(
                    text = "Open SmartWake on your Galaxy Watch to sync your wake window.",
                    fontSize = 14.sp,
                    color = PhonePalette.TextSecondary
                )
            } else {
                val timeStr = formatClock(context, config.hour, config.minute)
                val startMin = ((config.hour * 60 + config.minute) - config.windowMinutes + 1440) % 1440
                val startStr = formatClock(context, startMin / 60, startMin % 60)

                Text(
                    text = timeStr,
                    fontSize = 40.sp,
                    fontWeight = FontWeight.Bold,
                    color = PhonePalette.TextPrimary,
                    letterSpacing = (-1).sp
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MetricChip("Window", "$startStr - $timeStr", PhonePalette.AuroraTeal, Modifier.weight(1f))
                    MetricChip("Sensitivity", config.sensitivity.label, PhonePalette.DawnAmber, Modifier.weight(0.75f))
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MetricChip("Pattern", config.vibrationPattern.label, PhonePalette.Lavender, Modifier.weight(1f))
                    MetricChip("Haptics", config.vibrationIntensity.label, PhonePalette.AuroraCyan, Modifier.weight(0.75f))
                }

                val lastFireMs = PhoneStorage.loadLastWatchFire(context)
                if (lastFireMs > 0L) {
                    val fireStr = SimpleDateFormat("MMM d, h:mm a", Locale.getDefault()).format(Date(lastFireMs))
                    Text(
                        text = "Last watch ring: $fireStr",
                        fontSize = 11.sp,
                        color = PhonePalette.AuroraTeal.copy(alpha = 0.85f)
                    )
                }
            }
        }
    }
}

@Composable
private fun MetricChip(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0x14FFFFFF))
            .border(0.75.dp, Color(0x22FFFFFF), RoundedCornerShape(16.dp))
            .padding(horizontal = 12.dp, vertical = 9.dp)
    ) {
        Text(text = label, fontSize = 10.sp, color = PhonePalette.TextMuted)
        Spacer(Modifier.height(2.dp))
        Text(text = value, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = accent)
    }
}

@Composable
private fun DeadWatchFailsafeCard(
    enabled: Boolean,
    syncedConfig: AlarmConfig?,
    onToggle: (Boolean) -> Unit,
    onTestFailsafe: () -> Unit
) {
    val armedAndWaiting = enabled && syncedConfig?.enabled == true

    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        accentColor = if (armedAndWaiting) PhonePalette.DawnAmber else null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Dead-Watch Failsafe",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = PhonePalette.TextPrimary
                    )
                    Text(
                        text = if (armedAndWaiting)
                            "Phone backup armed (+1 min after target if watch dies)"
                        else
                            "Rings your phone if your watch runs out of battery overnight",
                        fontSize = 12.sp,
                        color = PhonePalette.TextSecondary
                    )
                }
                Spacer(Modifier.width(12.dp))
                Switch(
                    checked = enabled,
                    onCheckedChange = onToggle,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = PhonePalette.Obsidian,
                        checkedTrackColor = PhonePalette.DawnAmber,
                        uncheckedThumbColor = PhonePalette.TextSecondary,
                        uncheckedTrackColor = Color(0x22FFFFFF)
                    )
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                Text(
                    text = "Test Backup Alarm",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = PhonePalette.DawnAmber,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(PhonePalette.DawnAmber.copy(alpha = 0.14f))
                        .clickable(onClick = onTestFailsafe)
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun SleepWindowTelemetryCard(log: WakeSessionLog) {
    val context = LocalContext.current
    val wokeCal = Calendar.getInstance().apply { timeInMillis = log.triggeredTimeMs }
    val targetCal = Calendar.getInstance().apply { timeInMillis = log.targetTimeMs }
    val wokeStr = formatClock(context, wokeCal.get(Calendar.HOUR_OF_DAY), wokeCal.get(Calendar.MINUTE))
    val targetStr = formatClock(context, targetCal.get(Calendar.HOUR_OF_DAY), targetCal.get(Calendar.MINUTE))
    val earlyMin = ((log.targetTimeMs - log.triggeredTimeMs) / 60_000L).coerceAtLeast(0L)
    val dateStr = SimpleDateFormat("EEE, MMM d", Locale.getDefault()).format(Date(log.triggeredTimeMs))

    val activeEpochs = log.epochs.filter { !it.isCalibration }
    val peakHr = log.epochs.maxOfOrNull { it.heartRateBpm } ?: log.baselineHrBpm

    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column {
                    Text(
                        text = dateStr.uppercase(),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.1.sp,
                        color = PhonePalette.TextMuted
                    )
                    Text(
                        text = wokeStr,
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Bold,
                        color = PhonePalette.DawnAmber
                    )
                    Text(
                        text = when (log.triggerReason) {
                            WakeTriggerReason.LIGHT_SLEEP_DETECTED ->
                                if (earlyMin > 0) "Light sleep caught ${earlyMin}m before $targetStr"
                                else "Light sleep caught right at $targetStr"
                            WakeTriggerReason.HARD_DEADLINE_FAILSAFE -> "Reached target deadline $targetStr"
                            WakeTriggerReason.SNOOZE_DEADLINE -> "Snooze wake at $wokeStr"
                        },
                        fontSize = 12.sp,
                        color = PhonePalette.AuroraTeal
                    )
                }

                Column(horizontalAlignment = Alignment.End) {
                    Text("Base HR", fontSize = 10.sp, color = PhonePalette.TextMuted)
                    if (log.baselineHrBpm > 0f) {
                        Text(
                            "${log.baselineHrBpm.toInt()} bpm",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = PhonePalette.TextPrimary
                        )
                        Spacer(Modifier.height(4.dp))
                        Text("Peak ${peakHr.toInt()} bpm", fontSize = 10.sp, color = PhonePalette.TextSecondary)
                    } else {
                        Text(
                            "-- bpm",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = PhonePalette.TextSecondary
                        )
                        Spacer(Modifier.height(4.dp))
                        Text("Off wrist / No HR", fontSize = 10.sp, color = PhonePalette.TextMuted)
                    }
                }
            }

            // Smooth area + line light-sleep confidence graph
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(148.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color(0x14000000))
                    .border(0.75.dp, Color(0x1FFFFFFF), RoundedCornerShape(18.dp))
                    .padding(horizontal = 12.dp, vertical = 14.dp)
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val scores = activeEpochs.map { it.lightSleepScore }
                    val maxScore = (scores.maxOrNull() ?: 1.2f).coerceAtLeast(1.25f)

                    // Trigger threshold dashed line (score == 1.0)
                    val threshY = size.height * (1f - (1.0f / maxScore))
                    drawLine(
                        color = PhonePalette.DawnAmber.copy(alpha = 0.45f),
                        start = Offset(0f, threshY),
                        end = Offset(size.width, threshY),
                        strokeWidth = 1.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
                    )

                    if (scores.size >= 2) {
                        val stepX = size.width / (scores.size - 1)
                        val linePath = Path()
                        val fillPath = Path()

                        scores.forEachIndexed { idx, s ->
                            val x = idx * stepX
                            val y = size.height * (1f - (s / maxScore).coerceIn(0f, 1f))
                            if (idx == 0) {
                                linePath.moveTo(x, y)
                                fillPath.moveTo(x, size.height)
                                fillPath.lineTo(x, y)
                            } else {
                                val prevX = (idx - 1) * stepX
                                val prevY = size.height * (1f - (scores[idx - 1] / maxScore).coerceIn(0f, 1f))
                                val midX = (prevX + x) / 2f
                                linePath.cubicTo(midX, prevY, midX, y, x, y)
                                fillPath.cubicTo(midX, prevY, midX, y, x, y)
                            }
                        }
                        fillPath.lineTo(size.width, size.height)
                        fillPath.close()

                        drawPath(
                            path = fillPath,
                            brush = Brush.verticalGradient(
                                listOf(
                                    PhonePalette.AuroraTeal.copy(alpha = 0.34f),
                                    Color.Transparent
                                )
                            )
                        )
                        drawPath(
                            path = linePath,
                            brush = Brush.horizontalGradient(
                                listOf(PhonePalette.AuroraCyan, PhonePalette.AuroraTeal, PhonePalette.DawnAmber)
                            ),
                            style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                        )

                        // Glowing trigger point at final epoch
                        val lastY = size.height * (1f - (scores.last() / maxScore).coerceIn(0f, 1f))
                        drawCircle(
                            color = PhonePalette.DawnAmber.copy(alpha = 0.32f),
                            radius = 9.dp.toPx(),
                            center = Offset(size.width, lastY)
                        )
                        drawCircle(
                            color = PhonePalette.DawnAmber,
                            radius = 4.dp.toPx(),
                            center = Offset(size.width, lastY)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Window Start", fontSize = 10.sp, color = PhonePalette.TextMuted)
                Text("${log.epochs.size} epochs recorded", fontSize = 10.sp, color = PhonePalette.TextSecondary)
                Text("Wake Trigger", fontSize = 10.sp, color = PhonePalette.DawnAmber)
            }
        }
    }
}

@Composable
private fun EmptyLogsGlassCard(onLoadSample: () -> Unit) {
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "No Wake Logs Yet",
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = PhonePalette.TextPrimary
            )
            Text(
                text = "After your first night with SmartWake, your 30-second light-sleep curve, heart rate baseline, and exact trigger minute will sync here automatically.",
                fontSize = 13.sp,
                color = PhonePalette.TextSecondary
            )
            Spacer(Modifier.height(4.dp))
            GlassCard(
                shape = RoundedCornerShape(50),
                accentColor = PhonePalette.AuroraTeal,
                onClick = onLoadSample
            ) {
                Text(
                    text = "Preview Sample Telemetry",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = PhonePalette.AuroraTeal,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp)
                )
            }
        }
    }
}

@Composable
private fun SessionHistoryRow(
    log: WakeSessionLog,
    selected: Boolean,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val wokeCal = Calendar.getInstance().apply { timeInMillis = log.triggeredTimeMs }
    val targetCal = Calendar.getInstance().apply { timeInMillis = log.targetTimeMs }
    val wokeStr = formatClock(context, wokeCal.get(Calendar.HOUR_OF_DAY), wokeCal.get(Calendar.MINUTE))
    val targetStr = formatClock(context, targetCal.get(Calendar.HOUR_OF_DAY), targetCal.get(Calendar.MINUTE))
    val dateStr = SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(log.triggeredTimeMs))

    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        accentColor = if (selected) PhonePalette.AuroraTeal else null,
        onClick = onClick
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "$dateStr - Woke $wokeStr",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = PhonePalette.TextPrimary
                )
                val hrSummary = if (log.baselineHrBpm > 0f) "Base HR ${log.baselineHrBpm.toInt()} bpm" else "No HR"
                Text(
                    text = "Target $targetStr • $hrSummary",
                    fontSize = 11.sp,
                    color = PhonePalette.TextSecondary
                )
            }
            Text(
                text = if (log.triggerReason == WakeTriggerReason.LIGHT_SLEEP_DETECTED) "Light Sleep" else "Target",
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (log.triggerReason == WakeTriggerReason.LIGHT_SLEEP_DETECTED) PhonePalette.AuroraTeal else PhonePalette.DawnAmber
            )
        }
    }
}

@Composable
private fun GlassCard(
    modifier: Modifier = Modifier,
    shape: RoundedCornerShape = RoundedCornerShape(26.dp),
    accentColor: Color? = null,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val fill = if (accentColor != null) {
        Brush.verticalGradient(
            listOf(accentColor.copy(alpha = 0.16f), Color(0x14FFFFFF))
        )
    } else {
        Brush.verticalGradient(listOf(PhonePalette.GlassTop, PhonePalette.GlassBottom))
    }
    val border = if (accentColor != null) {
        Brush.verticalGradient(listOf(accentColor.copy(alpha = 0.55f), accentColor.copy(alpha = 0.12f)))
    } else {
        Brush.verticalGradient(listOf(PhonePalette.BorderTop, PhonePalette.BorderBottom))
    }

    val base = modifier
        .clip(shape)
        .background(fill, shape)
        .border(1.dp, border, shape)

    val mod = if (onClick != null) base.springPress(onClick) else base
    Box(modifier = mod, content = content)
}

private fun Modifier.springPress(onClick: () -> Unit): Modifier = composed {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "cardSpring"
    )
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .clickable(
            interactionSource = interactionSource,
            indication = null,
            onClick = onClick
        )
}

private fun formatClock(context: android.content.Context, hour24: Int, minute: Int): String {
    return if (DateFormat.is24HourFormat(context)) {
        String.format(Locale.getDefault(), "%02d:%02d", hour24, minute)
    } else {
        val h12 = when {
            hour24 == 0 -> 12
            hour24 > 12 -> hour24 - 12
            else -> hour24
        }
        val amPm = if (hour24 < 12) "AM" else "PM"
        String.format(Locale.getDefault(), "%d:%02d %s", h12, minute, amPm)
    }
}


