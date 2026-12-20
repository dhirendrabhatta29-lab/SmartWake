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
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.smartwake.shared.AlarmConfig
import com.smartwake.shared.AlarmSoundCategory
import com.smartwake.shared.DataLayerPaths
import com.smartwake.shared.QolSettings
import com.smartwake.shared.WakeSessionLog
import com.smartwake.shared.WakeTriggerReason
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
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

private enum class PhoneTab(val label: String) {
    HOME("Home"),
    MORNINGS("Mornings"),
    TELEMETRY("Telemetry"),
    SETTINGS("Settings")
}

private object PhonePalette {
    val Obsidian = Color(0xFF04070D)
    val NavBarBg = Color(0xEE0B111C)
    val GlassTop = Color(0x22FFFFFF)
    val GlassBottom = Color(0x0EFFFFFF)
    val BorderTop = Color(0x3DFFFFFF)
    val BorderBottom = Color(0x0DFFFFFF)

    val AuroraTeal = Color(0xFF5EEAD4)
    val AuroraCyan = Color(0xFF38BDF8)
    val DawnAmber = Color(0xFFFCD34D)
    val DawnWarm = Color(0xFFF59E0B)
    val Lavender = Color(0xFFC4B5FD)
    val RoseAlert = Color(0xFFFB7185)

    val TextPrimary = Color(0xFFF8FAFC)
    val TextSecondary = Color(0xFF94A3B8)
    val TextMuted = Color(0xFF64748B)
}

@Composable
private fun SmartWakeCompanionScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current

    var currentTab by remember { mutableStateOf(PhoneTab.HOME) }
    var syncedConfig by remember { mutableStateOf(PhoneStorage.loadSyncedConfig(context)) }
    var logs by remember { mutableStateOf(PhoneStorage.loadSessionLogs(context)) }
    var selectedLogId by remember { mutableStateOf(logs.firstOrNull()?.sessionId) }
    var failsafeEnabled by remember { mutableStateOf(PhoneStorage.isFailsafeEnabled(context)) }
    var watchNodeName by remember { mutableStateOf<String?>(null) }
    var permRefreshTick by remember { mutableIntStateOf(0) }

    // Health Connect state
    val healthAvailable = remember { HealthConnectManager.isAvailable(context) }
    var healthConnected by remember { mutableStateOf(false) }
    var healthSleep by remember { mutableStateOf<SamsungHealthSleepSummary?>(null) }

    // QoL & Sound & Gemini state
    var qolSettings by remember { mutableStateOf(PhoneStorage.loadQolSettings(context)) }
    var activeCategory by remember { mutableStateOf(PhoneStorage.loadActiveSoundCategory(context)) }
    var cycleSounds by remember { mutableStateOf(PhoneStorage.isCycleSoundsEnabled(context)) }
    var soundFiles by remember { mutableStateOf(AlarmSoundManager.listSounds(context, activeCategory)) }
    var previewTick by remember { mutableIntStateOf(0) }

    var geminiKeyInput by remember { mutableStateOf(PhoneStorage.loadGeminiApiKey(context)) }
    var geminiSavedKey by remember { mutableStateOf(PhoneStorage.loadGeminiApiKey(context)) }
    var aiLoading by remember { mutableStateOf(false) }
    var aiError by remember { mutableStateOf<String?>(null) }
    var aiText by remember { mutableStateOf<String?>(null) }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permRefreshTick++ }

    val healthPermLauncher = rememberLauncherForActivityResult(
        PermissionController.createRequestPermissionResultContract()
    ) { granted ->
        scope.launch {
            healthConnected = granted.containsAll(HealthConnectManager.PERMISSIONS) ||
                HealthConnectManager.hasPermissions(context)
            if (healthConnected) {
                healthSleep = HealthConnectManager.readLatestSleepSummary(context)
            }
        }
    }

    val soundPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            AlarmSoundManager.importSound(context, activeCategory, uri)
            soundFiles = AlarmSoundManager.listSounds(context, activeCategory)
        }
    }

    fun syncQolToWatch(updated: QolSettings) {
        qolSettings = updated
        PhoneStorage.saveQolSettings(context, updated)
        scope.launch {
            runCatching {
                val req = PutDataMapRequest.create(DataLayerPaths.QOL_SETTINGS).apply {
                    dataMap.putString(DataLayerPaths.KEY_JSON, Json.encodeToString(updated))
                    dataMap.putLong(DataLayerPaths.KEY_TIMESTAMP, System.currentTimeMillis())
                }.asPutDataRequest().setUrgent()
                Wearable.getDataClient(context).putDataItem(req).await()
            }
        }
    }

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
            if (healthAvailable) {
                healthConnected = HealthConnectManager.hasPermissions(context)
                if (healthConnected) {
                    healthSleep = HealthConnectManager.readLatestSleepSummary(context)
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
        onDispose {
            AlarmSoundManager.stopPreview()
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val selectedLog = logs.firstOrNull { it.sessionId == selectedLogId } ?: logs.firstOrNull()
    val aiCacheKey = selectedLog?.sessionId ?: healthSleep?.endTimeMs?.toString() ?: "none"

    LaunchedEffect(aiCacheKey) {
        aiText = PhoneStorage.loadAiExplanation(context, aiCacheKey)
        aiError = null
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

    Scaffold(
        containerColor = PhonePalette.Obsidian
    ) { _ ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(PhonePalette.Obsidian)
        ) {
            AmbientBlurBackdrop(alarmActive = syncedConfig?.enabled == true)

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding(),
                contentPadding = PaddingValues(
                    start = 20.dp,
                    end = 20.dp,
                    top = 18.dp,
                    bottom = 112.dp
                ),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item(key = "header") {
                    CompanionHeader(
                        watchName = watchNodeName,
                        onRefresh = ::refreshState
                    )
                }

                when (currentTab) {
                    PhoneTab.HOME -> {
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

                        item(key = "watch_status") {
                            WatchAlarmHeroCard(
                                config = syncedConfig,
                                soundCategory = activeCategory
                            )
                        }

                        item(key = "home_sleep_data") {
                            HomeSleepDataCard(
                                healthAvailable = healthAvailable,
                                healthConnected = healthConnected,
                                healthSleep = healthSleep,
                                latestLog = logs.firstOrNull(),
                                onConnectHealth = {
                                    healthPermLauncher.launch(HealthConnectManager.PERMISSIONS)
                                },
                                onOpenTelemetry = { currentTab = PhoneTab.TELEMETRY }
                            )
                        }
                    }

                    PhoneTab.MORNINGS -> {
                        item(key = "mornings_header") {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Recent Mornings",
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = PhonePalette.TextPrimary
                                )
                                if (logs.any { it.sessionId.startsWith("sample-") }) {
                                    Text(
                                        text = "Clear Sample",
                                        fontSize = 12.sp,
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

                        if (logs.isEmpty()) {
                            item(key = "empty_mornings") {
                                EmptyLogsGlassCard(
                                    onLoadSample = {
                                        val demo = PhoneStorage.createDemoSessionLog()
                                        PhoneStorage.appendSessionLog(context, demo)
                                        refreshState()
                                        selectedLogId = demo.sessionId
                                    }
                                )
                            }
                        } else {
                            items(logs, key = { it.sessionId }) { log ->
                                SessionHistoryRow(
                                    log = log,
                                    selected = log.sessionId == selectedLog?.sessionId,
                                    onClick = {
                                        selectedLogId = log.sessionId
                                        currentTab = PhoneTab.TELEMETRY
                                    }
                                )
                            }
                        }
                    }

                    PhoneTab.TELEMETRY -> {
                        item(key = "telemetry_title") {
                            Text(
                                text = "Wake Telemetry",
                                fontSize = 18.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = PhonePalette.TextPrimary
                            )
                        }

                        item(key = "telemetry_chart") {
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

                        item(key = "ai_explanation") {
                            GeminiInsightCard(
                                hasApiKey = geminiSavedKey.isNotBlank(),
                                loading = aiLoading,
                                error = aiError,
                                explanation = aiText,
                                onGenerate = {
                                    aiLoading = true
                                    aiError = null
                                    scope.launch {
                                        val res = GeminiSleepAdvisor.generateSleepExplanation(
                                            apiKey = geminiSavedKey,
                                            log = selectedLog,
                                            healthSleep = healthSleep
                                        )
                                        aiLoading = false
                                        res.onSuccess { text ->
                                            aiText = text
                                            PhoneStorage.saveAiExplanation(context, aiCacheKey, text)
                                        }.onFailure { err ->
                                            aiError = err.message ?: "Failed to generate insight"
                                        }
                                    }
                                },
                                onOpenSettings = { currentTab = PhoneTab.SETTINGS }
                            )
                        }
                    }

                    PhoneTab.SETTINGS -> {
                        item(key = "settings_safety_hdr") {
                            SettingsSectionLabel("ALARM SAFETY")
                        }
                        item(key = "failsafe_card") {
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

                        item(key = "settings_audio_hdr") {
                            SettingsSectionLabel("AUDIO & WAKE")
                        }
                        item(key = "sound_categories_card") {
                            AlarmSoundCategoriesCard(
                                activeCategory = activeCategory,
                                cycleSounds = cycleSounds,
                                soundFiles = soundFiles,
                                previewTick = previewTick,
                                onSelectCategory = { cat ->
                                    AlarmSoundManager.stopPreview()
                                    activeCategory = cat
                                    PhoneStorage.saveActiveSoundCategory(context, cat)
                                    soundFiles = AlarmSoundManager.listSounds(context, cat)
                                    previewTick++
                                },
                                onToggleCycle = { enabled ->
                                    cycleSounds = enabled
                                    PhoneStorage.setCycleSoundsEnabled(context, enabled)
                                },
                                onAddSound = {
                                    soundPickerLauncher.launch(arrayOf("audio/*"))
                                },
                                onTogglePreview = { file ->
                                    AlarmSoundManager.togglePreview(context, file) {
                                        previewTick++
                                    }
                                    previewTick++
                                },
                                onDeleteSound = { file ->
                                    AlarmSoundManager.deleteSound(file)
                                    soundFiles = AlarmSoundManager.listSounds(context, activeCategory)
                                    previewTick++
                                }
                            )
                        }

                        item(key = "settings_integrations_hdr") {
                            SettingsSectionLabel("INTEGRATIONS")
                        }
                        item(key = "health_connect_card") {
                            HealthConnectSettingsCard(
                                available = healthAvailable,
                                connected = healthConnected,
                                onConnect = {
                                    healthPermLauncher.launch(HealthConnectManager.PERMISSIONS)
                                },
                                onRefresh = { refreshState() }
                            )
                        }

                        item(key = "gemini_settings_card") {
                            GeminiApiKeyCard(
                                apiKeyInput = geminiKeyInput,
                                savedKey = geminiSavedKey,
                                onValueChange = { geminiKeyInput = it },
                                onSave = {
                                    PhoneStorage.saveGeminiApiKey(context, geminiKeyInput)
                                    geminiSavedKey = PhoneStorage.loadGeminiApiKey(context)
                                }
                            )
                        }

                        item(key = "settings_behavior_hdr") {
                            SettingsSectionLabel("BEHAVIOR")
                        }
                        item(key = "qol_card") {
                            QolSettingsCard(
                                settings = qolSettings,
                                onUpdate = ::syncQolToWatch
                            )
                        }
                    }
                }
            }

            // Sleek floating pill dock hovering above bottom edge
            FloatingDockNavBar(
                currentTab = currentTab,
                onSelect = { currentTab = it },
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }
    }
}

@Composable
private fun SettingsSectionLabel(title: String) {
    Text(
        text = title,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 1.4.sp,
        color = PhonePalette.TextMuted,
        modifier = Modifier.padding(start = 6.dp, top = 4.dp)
    )
}

@Composable
private fun FloatingDockNavBar(
    currentTab: PhoneTab,
    onSelect: (PhoneTab) -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(32.dp))
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xE6141C2B), Color(0xF20B101A))
                    )
                )
                .border(
                    1.dp,
                    Brush.verticalGradient(
                        listOf(Color(0x38FFFFFF), Color(0x12FFFFFF))
                    ),
                    RoundedCornerShape(32.dp)
                )
                .padding(horizontal = 8.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            PhoneTab.entries.forEach { tab ->
                val selected = tab == currentTab
                val contentColor by animateColorAsState(
                    targetValue = if (selected) PhonePalette.AuroraTeal else PhonePalette.TextMuted,
                    animationSpec = tween(200),
                    label = "dockColor"
                )
                val pillBg by animateColorAsState(
                    targetValue = if (selected) PhonePalette.AuroraTeal.copy(alpha = 0.16f) else Color.Transparent,
                    animationSpec = tween(200),
                    label = "dockPill"
                )
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(24.dp))
                        .background(pillBg)
                        .clickable { onSelect(tab) }
                        .padding(vertical = 8.dp)
                ) {
                    DockTabIcon(tab = tab, color = contentColor)
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = tab.label,
                        fontSize = 10.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = contentColor,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}

@Composable
private fun DockTabIcon(tab: PhoneTab, color: Color) {
    Canvas(modifier = Modifier.size(18.dp)) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        when (tab) {
            PhoneTab.HOME -> {
                val path = Path().apply {
                    moveTo(w * 0.14f, h * 0.48f)
                    lineTo(w * 0.50f, h * 0.16f)
                    lineTo(w * 0.86f, h * 0.48f)
                    moveTo(w * 0.26f, h * 0.42f)
                    lineTo(w * 0.26f, h * 0.84f)
                    lineTo(w * 0.74f, h * 0.84f)
                    lineTo(w * 0.74f, h * 0.42f)
                }
                drawPath(path, color, style = stroke)
            }
            PhoneTab.MORNINGS -> {
                drawLine(color, Offset(w * 0.14f, h * 0.72f), Offset(w * 0.86f, h * 0.72f), stroke.width, StrokeCap.Round)
                drawArc(
                    color = color,
                    startAngle = 180f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = Offset(w * 0.26f, h * 0.46f),
                    size = androidx.compose.ui.geometry.Size(w * 0.48f, h * 0.50f),
                    style = stroke
                )
                drawLine(color, Offset(w * 0.50f, h * 0.18f), Offset(w * 0.50f, h * 0.32f), stroke.width, StrokeCap.Round)
            }
            PhoneTab.TELEMETRY -> {
                val path = Path().apply {
                    moveTo(w * 0.10f, h * 0.56f)
                    lineTo(w * 0.30f, h * 0.56f)
                    lineTo(w * 0.44f, h * 0.24f)
                    lineTo(w * 0.58f, h * 0.80f)
                    lineTo(w * 0.72f, h * 0.52f)
                    lineTo(w * 0.90f, h * 0.52f)
                }
                drawPath(path, color, style = stroke)
            }
            PhoneTab.SETTINGS -> {
                val ys = listOf(h * 0.28f, h * 0.50f, h * 0.72f)
                val xs = listOf(w * 0.36f, w * 0.66f, w * 0.46f)
                ys.forEachIndexed { idx, y ->
                    drawLine(color, Offset(w * 0.14f, y), Offset(w * 0.86f, y), stroke.width * 0.85f, StrokeCap.Round)
                    drawCircle(color, radius = 2.4.dp.toPx(), center = Offset(xs[idx], y))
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
                colors = listOf(primaryOrb.copy(alpha = 0.24f), Color.Transparent),
                center = Offset(size.width * 0.15f, size.height * 0.08f),
                radius = size.width * 0.85f
            ),
            radius = size.width * 0.85f,
            center = Offset(size.width * 0.15f, size.height * 0.08f)
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(PhonePalette.DawnWarm.copy(alpha = 0.16f), Color.Transparent),
                center = Offset(size.width * 0.92f, size.height * 0.42f),
                radius = size.width * 0.78f
            ),
            radius = size.width * 0.78f,
            center = Offset(size.width * 0.92f, size.height * 0.42f)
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

        Text(
            text = "Sync",
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = PhonePalette.AuroraTeal,
            modifier = Modifier
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onRefresh
                )
                .padding(horizontal = 6.dp, vertical = 8.dp)
        )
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
private fun WatchAlarmHeroCard(
    config: AlarmConfig?,
    soundCategory: AlarmSoundCategory
) {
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
                    MetricChip("Phone Sound", soundCategory.label, PhonePalette.AuroraCyan, Modifier.weight(0.75f))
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
private fun HomeSleepDataCard(
    healthAvailable: Boolean,
    healthConnected: Boolean,
    healthSleep: SamsungHealthSleepSummary?,
    latestLog: WakeSessionLog?,
    onConnectHealth: () -> Unit,
    onOpenTelemetry: () -> Unit
) {
    val timeFmt = remember { SimpleDateFormat("h:mm a", Locale.getDefault()) }

    GlassCard(modifier = Modifier.fillMaxWidth()) {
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
                    text = "LAST NIGHT'S SLEEP",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.2.sp,
                    color = PhonePalette.TextSecondary
                )
                if (healthSleep != null) {
                    Text(
                        text = healthSleep.sourceName,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = PhonePalette.AuroraCyan
                    )
                }
            }

            if (healthSleep != null) {
                val hrs = healthSleep.totalMinutes / 60
                val mins = healthSleep.totalMinutes % 60
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom
                ) {
                    Column {
                        Text(
                            text = "${hrs}h ${mins}m",
                            fontSize = 30.sp,
                            fontWeight = FontWeight.Bold,
                            color = PhonePalette.TextPrimary
                        )
                        Text(
                            text = "${timeFmt.format(Date(healthSleep.startTimeMs))} → ${timeFmt.format(Date(healthSleep.endTimeMs))}",
                            fontSize = 12.sp,
                            color = PhonePalette.TextSecondary
                        )
                    }
                    if (healthSleep.avgHrBpm > 0) {
                        Column(horizontalAlignment = Alignment.End) {
                            Text("Avg HR", fontSize = 10.sp, color = PhonePalette.TextMuted)
                            Text(
                                text = "${healthSleep.avgHrBpm} bpm",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = PhonePalette.AuroraTeal
                            )
                            Text(
                                text = "${healthSleep.minHrBpm}-${healthSleep.maxHrBpm} bpm",
                                fontSize = 10.sp,
                                color = PhonePalette.TextSecondary
                            )
                        }
                    }
                }

                // Stage proportion bar
                val totalStage = (healthSleep.deepMinutes + healthSleep.lightMinutes + healthSleep.remMinutes + healthSleep.awakeMinutes)
                    .coerceAtLeast(1)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(RoundedCornerShape(50))
                ) {
                    if (healthSleep.deepMinutes > 0) {
                        Box(
                            Modifier
                                .weight(healthSleep.deepMinutes.toFloat() / totalStage)
                                .fillMaxSize()
                                .background(Color(0xFF6366F1))
                        )
                    }
                    if (healthSleep.remMinutes > 0) {
                        Box(
                            Modifier
                                .weight(healthSleep.remMinutes.toFloat() / totalStage)
                                .fillMaxSize()
                                .background(PhonePalette.AuroraCyan)
                        )
                    }
                    if (healthSleep.lightMinutes > 0) {
                        Box(
                            Modifier
                                .weight(healthSleep.lightMinutes.toFloat() / totalStage)
                                .fillMaxSize()
                                .background(PhonePalette.AuroraTeal)
                        )
                    }
                    if (healthSleep.awakeMinutes > 0) {
                        Box(
                            Modifier
                                .weight(healthSleep.awakeMinutes.toFloat() / totalStage)
                                .fillMaxSize()
                                .background(PhonePalette.DawnWarm)
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Deep ${healthSleep.deepMinutes}m", fontSize = 11.sp, color = Color(0xFFA5B4FC))
                    Text("REM ${healthSleep.remMinutes}m", fontSize = 11.sp, color = PhonePalette.AuroraCyan)
                    Text("Light ${healthSleep.lightMinutes}m", fontSize = 11.sp, color = PhonePalette.AuroraTeal)
                    Text("Awake ${healthSleep.awakeMinutes}m", fontSize = 11.sp, color = PhonePalette.DawnAmber)
                }
            } else if (!healthAvailable) {
                Text(
                    text = "Health Connect is not available on this device. Watch wake telemetry will still appear here.",
                    fontSize = 13.sp,
                    color = PhonePalette.TextSecondary
                )
            } else if (!healthConnected) {
                Text(
                    text = "Connect Samsung Health (via Health Connect) to see your sleep stages and overnight heart rate here.",
                    fontSize = 13.sp,
                    color = PhonePalette.TextSecondary
                )
                Text(
                    text = "Connect Samsung Health",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = PhonePalette.Obsidian,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(PhonePalette.AuroraTeal)
                        .clickable(onClick = onConnectHealth)
                        .padding(horizontal = 16.dp, vertical = 9.dp)
                )
            } else {
                Text(
                    text = "Connected to Health Connect. No sleep session recorded in the last 36 hours yet.",
                    fontSize = 13.sp,
                    color = PhonePalette.TextSecondary
                )
            }

            if (latestLog != null) {
                val onsetStr = if (latestLog.sleepDetectedAtMs > 0L) {
                    "Onset ${timeFmt.format(Date(latestLog.sleepDetectedAtMs))} • "
                } else ""
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0x14FFFFFF))
                        .clickable(onClick = onOpenTelemetry)
                        .padding(horizontal = 14.dp, vertical = 11.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${onsetStr}Stillness ${latestLog.stillnessMinutes}m • ${latestLog.epochs.size} epochs",
                        fontSize = 12.sp,
                        color = PhonePalette.TextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = "Details →",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = PhonePalette.AuroraTeal,
                        maxLines = 1,
                        softWrap = false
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
        Text(text = label, fontSize = 10.sp, color = PhonePalette.TextMuted, maxLines = 1)
        Spacer(Modifier.height(2.dp))
        Text(
            text = value,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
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
                        text = "Dead-Watch & Unanswered Failsafe",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = PhonePalette.TextPrimary
                    )
                    Text(
                        text = if (armedAndWaiting)
                            "Rings phone if watch is unanswered (2m) or offline (+3m)"
                        else
                            "Rings your phone if your watch is unanswered or out of battery",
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
private fun AlarmSoundCategoriesCard(
    activeCategory: AlarmSoundCategory,
    cycleSounds: Boolean,
    soundFiles: List<File>,
    @Suppress("UNUSED_PARAMETER") previewTick: Int,
    onSelectCategory: (AlarmSoundCategory) -> Unit,
    onToggleCycle: (Boolean) -> Unit,
    onAddSound: () -> Unit,
    onTogglePreview: (File) -> Unit,
    onDeleteSound: (File) -> Unit
) {
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Alarm Sounds & Categories",
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = PhonePalette.TextPrimary
            )
            Text(
                text = "Pick a category and add your own audio files. SmartWake cycles through them each morning.",
                fontSize = 12.sp,
                color = PhonePalette.TextSecondary
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AlarmSoundCategory.entries.forEach { cat ->
                    val selected = cat == activeCategory
                    Text(
                        text = cat.label,
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) PhonePalette.Obsidian else PhonePalette.TextPrimary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (selected) PhonePalette.AuroraTeal else Color(0x18FFFFFF))
                            .clickable { onSelectCategory(cat) }
                            .padding(horizontal = 14.dp, vertical = 7.dp)
                    )
                }
            }

            if (activeCategory == AlarmSoundCategory.DEFAULT) {
                Text(
                    text = "Using your phone's built-in default alarm tone. Select Nature, Birds, Computer, Ambient, or Custom to add your own sounds.",
                    fontSize = 12.sp,
                    color = PhonePalette.TextMuted
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Cycle through ${activeCategory.label.lowercase()} sounds",
                        fontSize = 13.sp,
                        color = PhonePalette.TextPrimary
                    )
                    Switch(
                        checked = cycleSounds,
                        onCheckedChange = onToggleCycle,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = PhonePalette.Obsidian,
                            checkedTrackColor = PhonePalette.AuroraTeal
                        )
                    )
                }

                if (soundFiles.isEmpty()) {
                    Text(
                        text = "No sounds in ${activeCategory.label} yet (falls back to default tone until you add one).",
                        fontSize = 12.sp,
                        color = PhonePalette.TextMuted
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        soundFiles.forEach { file ->
                            val playing = AlarmSoundManager.isPreviewing(file)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color(0x14FFFFFF))
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = file.nameWithoutExtension,
                                    fontSize = 13.sp,
                                    color = PhonePalette.TextPrimary,
                                    modifier = Modifier.weight(1f)
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(
                                        text = if (playing) "Stop" else "Play",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = PhonePalette.AuroraTeal,
                                        modifier = Modifier
                                            .clickable { onTogglePreview(file) }
                                            .padding(4.dp)
                                    )
                                    Text(
                                        text = "Remove",
                                        fontSize = 12.sp,
                                        color = PhonePalette.RoseAlert,
                                        modifier = Modifier
                                            .clickable { onDeleteSound(file) }
                                            .padding(4.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                Text(
                    text = "+ Add Sound to ${activeCategory.label}",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = PhonePalette.Obsidian,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(PhonePalette.AuroraTeal)
                        .clickable(onClick = onAddSound)
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun HealthConnectSettingsCard(
    available: Boolean,
    connected: Boolean,
    onConnect: () -> Unit,
    onRefresh: () -> Unit
) {
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Samsung Health (Health Connect)",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = PhonePalette.TextPrimary
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = when {
                        !available -> "Health Connect not installed"
                        connected -> "Connected • Reading sleep & heart rate"
                        else -> "Tap Connect to sync Samsung Health sleep data"
                    },
                    fontSize = 12.sp,
                    color = PhonePalette.TextSecondary
                )
            }
            if (available) {
                Spacer(Modifier.width(12.dp))
                Text(
                    text = if (connected) "Refresh" else "Connect",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (connected) PhonePalette.AuroraCyan else PhonePalette.Obsidian,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (connected) PhonePalette.AuroraCyan.copy(alpha = 0.16f) else PhonePalette.AuroraTeal)
                        .clickable { if (connected) onRefresh() else onConnect() }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun GeminiApiKeyCard(
    apiKeyInput: String,
    savedKey: String,
    onValueChange: (String) -> Unit,
    onSave: () -> Unit
) {
    GlassCard(modifier = Modifier.fillMaxWidth()) {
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
                Text(
                    text = "Gemini AI Sleep Insights",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = PhonePalette.TextPrimary
                )
                val isSaved = savedKey.isNotBlank() && apiKeyInput.trim() == savedKey.trim()
                Text(
                    text = if (isSaved) "Saved" else if (savedKey.isNotBlank()) "Modified" else "Not set",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isSaved) PhonePalette.AuroraTeal else PhonePalette.TextMuted,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (isSaved) PhonePalette.AuroraTeal.copy(alpha = 0.16f) else Color(0x14FFFFFF))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
            Text(
                text = if (savedKey.isNotBlank()) "API key saved locally on this device." else "Paste a Gemini API key to enable AI sleep explanations.",
                fontSize = 12.sp,
                color = PhonePalette.TextSecondary
            )
            OutlinedTextField(
                value = apiKeyInput,
                onValueChange = onValueChange,
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                placeholder = { Text("AIza...", color = PhonePalette.TextMuted) },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = PhonePalette.TextPrimary,
                    unfocusedTextColor = PhonePalette.TextPrimary,
                    focusedBorderColor = PhonePalette.AuroraTeal,
                    unfocusedBorderColor = Color(0x33FFFFFF)
                ),
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                Text(
                    text = "Save Key",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = PhonePalette.Obsidian,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(PhonePalette.AuroraTeal)
                        .clickable(onClick = onSave)
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun QolSettingsCard(
    settings: QolSettings,
    onUpdate: (QolSettings) -> Unit
) {
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Quality of Life",
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = PhonePalette.TextPrimary
            )

            QolToggleRow(
                title = "Hold-to-Dismiss (1.4s)",
                subtitle = "Prevents accidental sleep-tapping dismiss",
                checked = settings.holdToDismiss,
                onCheckedChange = { onUpdate(settings.copy(holdToDismiss = it)) }
            )

            QolToggleRow(
                title = "Watch Speaker Backup",
                subtitle = "Plays gentle watch tone if haptics go unanswered (45s)",
                checked = settings.watchSpeakerBackup,
                onCheckedChange = { onUpdate(settings.copy(watchSpeakerBackup = it)) }
            )

            QolToggleRow(
                title = "Gradual Volume Fade-In",
                subtitle = "Ramps phone alarm volume smoothly over 25s",
                checked = settings.gradualVolumeFadeIn,
                onCheckedChange = { onUpdate(settings.copy(gradualVolumeFadeIn = it)) }
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Snooze Duration",
                    fontSize = 13.sp,
                    color = PhonePalette.TextPrimary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(5, 10, 15).forEach { mins ->
                        val selected = settings.snoozeMinutes == mins
                        Text(
                            text = "${mins}m",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (selected) PhonePalette.Obsidian else PhonePalette.TextSecondary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(if (selected) PhonePalette.AuroraTeal else Color(0x18FFFFFF))
                                .clickable { onUpdate(settings.copy(snoozeMinutes = mins)) }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QolToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = PhonePalette.TextPrimary)
            Text(text = subtitle, fontSize = 11.sp, color = PhonePalette.TextSecondary)
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = PhonePalette.Obsidian,
                checkedTrackColor = PhonePalette.AuroraTeal
            )
        )
    }
}

@Composable
private fun GeminiInsightCard(
    hasApiKey: Boolean,
    loading: Boolean,
    error: String?,
    explanation: String?,
    onGenerate: () -> Unit,
    onOpenSettings: () -> Unit
) {
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        accentColor = PhonePalette.Lavender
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
                Text(
                    text = "GEMINI SLEEP EXPLANATION",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.2.sp,
                    color = PhonePalette.Lavender
                )
                if (hasApiKey && !loading) {
                    Text(
                        text = if (explanation == null) "Explain" else "Refresh",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = PhonePalette.Obsidian,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(PhonePalette.Lavender)
                            .clickable(onClick = onGenerate)
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                }
            }

            when {
                !hasApiKey -> {
                    Text(
                        text = "Add your Gemini API key in Settings to get an AI breakdown of your sleep stages and wake timing.",
                        fontSize = 13.sp,
                        color = PhonePalette.TextSecondary
                    )
                    Text(
                        text = "Open Settings",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = PhonePalette.Lavender,
                        modifier = Modifier.clickable(onClick = onOpenSettings)
                    )
                }
                loading -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            color = PhonePalette.Lavender,
                            strokeWidth = 2.dp
                        )
                        Text("Analyzing sleep & telemetry...", fontSize = 13.sp, color = PhonePalette.TextSecondary)
                    }
                }
                error != null -> {
                    Text(text = error, fontSize = 12.sp, color = PhonePalette.RoseAlert)
                }
                explanation != null -> {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        explanation.split("\n\n").filter { it.isNotBlank() }.forEach { block ->
                            val colonIdx = block.indexOf(':')
                            if (colonIdx in 3..34) {
                                val heading = block.substring(0, colonIdx).trim()
                                val bodyText = block.substring(colonIdx + 1).trim()
                                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(
                                        text = heading,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = PhonePalette.Lavender
                                    )
                                    Text(
                                        text = bodyText,
                                        fontSize = 13.sp,
                                        lineHeight = 19.sp,
                                        color = PhonePalette.TextPrimary
                                    )
                                }
                            } else {
                                Text(
                                    text = block.trim(),
                                    fontSize = 13.sp,
                                    lineHeight = 19.sp,
                                    color = PhonePalette.TextPrimary
                                )
                            }
                        }
                    }
                }
                else -> {
                    Text(
                        text = "Tap Explain to generate a personalized summary from your Samsung Health & watch telemetry.",
                        fontSize = 13.sp,
                        color = PhonePalette.TextSecondary
                    )
                }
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
                                listOf(PhonePalette.AuroraTeal.copy(alpha = 0.34f), Color.Transparent)
                            )
                        )
                        drawPath(
                            path = linePath,
                            brush = Brush.horizontalGradient(
                                listOf(PhonePalette.AuroraCyan, PhonePalette.AuroraTeal, PhonePalette.DawnAmber)
                            ),
                            style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                        )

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
                Text("Stillness ${log.stillnessMinutes}m", fontSize = 10.sp, color = PhonePalette.TextMuted)
                Text("${log.epochs.size} epochs recorded", fontSize = 10.sp, color = PhonePalette.TextSecondary)
                Text(
                    text = if (log.wasDismissedByUser) "Dismissed" else "Unanswered",
                    fontSize = 10.sp,
                    color = if (log.wasDismissedByUser) PhonePalette.AuroraTeal else PhonePalette.RoseAlert
                )
            }

            if (log.deepEpochs + log.lightEpochs + log.remEpochs + log.awakeEpochs > 0) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Deep ${log.deepEpochs}", fontSize = 11.sp, color = Color(0xFFA5B4FC))
                    Text("Light ${log.lightEpochs}", fontSize = 11.sp, color = PhonePalette.AuroraTeal)
                    Text("REM-like ${log.remEpochs}", fontSize = 11.sp, color = PhonePalette.AuroraCyan)
                    Text("Awake ${log.awakeEpochs}", fontSize = 11.sp, color = PhonePalette.DawnAmber)
                }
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
                    text = "$dateStr • Woke $wokeStr",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = PhonePalette.TextPrimary
                )
                val hrSummary = if (log.baselineHrBpm > 0f) "Base HR ${log.baselineHrBpm.toInt()} bpm" else "No HR"
                val statusStr = if (log.wasDismissedByUser) "" else " • Unanswered"
                Text(
                    text = "Target $targetStr • $hrSummary$statusStr",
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
