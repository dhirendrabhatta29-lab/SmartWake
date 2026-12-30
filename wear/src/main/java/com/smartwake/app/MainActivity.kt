package com.smartwake.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.AutoCenteringParams
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.PositionIndicator
import androidx.wear.compose.material.Scaffold
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.TimeText
import com.smartwake.app.ui.GlassCircleButton
import com.smartwake.app.ui.GlassSurfaceBox
import com.smartwake.app.ui.IconBack
import com.smartwake.app.ui.IconDawnBell
import com.smartwake.app.ui.IconPlusMinus
import com.smartwake.app.ui.IconSliders
import com.smartwake.app.ui.IconSparkPlay
import com.smartwake.app.ui.IconWaveChart
import com.smartwake.app.ui.SmartWakePalette
import com.smartwake.app.ui.fluidPress
import com.smartwake.app.ui.formatShortTime
import com.smartwake.app.ui.formatTimeForDevice
import com.smartwake.shared.AlarmConfig
import com.smartwake.shared.Sensitivity
import com.smartwake.shared.VibrationIntensity
import com.smartwake.shared.VibrationPattern
import com.smartwake.shared.WakeSessionLog
import com.smartwake.shared.WakeTriggerReason
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Calendar

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                SmartWakeWearApp()
            }
        }
    }
}

private enum class WearScreen { HOME, SETTINGS, LAST_LOG }
private enum class EditField { HOUR, MINUTE }

@Composable
fun SmartWakeWearApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var config by remember { mutableStateOf(AlarmStorage.loadConfig(context)) }
    var lastLog by remember { mutableStateOf(AlarmStorage.loadLastLog(context)) }
    var screen by remember { mutableStateOf(WearScreen.HOME) }
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                config = AlarmStorage.loadConfig(context)
                lastLog = AlarmStorage.loadLastLog(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { }

    fun applyConfig(newCfg: AlarmConfig) {
        val scheduled = runCatching {
            if (newCfg.enabled) {
                AlarmScheduler.schedule(context, newCfg)
            } else {
                AlarmScheduler.cancelAll(context)
                AlarmStorage.saveConfig(context, newCfg)
                newCfg
            }
        }.getOrElse {
            AlarmStorage.saveConfig(context, newCfg)
            newCfg
        }
        config = scheduled
        scope.launch { DataLayerSync.syncAlarmConfig(context, scheduled) }
    }

    // Any edit to time or settings keeps the alarm enabled unless user explicitly toggles it off
    fun updateKeepingEnabled(transform: (AlarmConfig) -> AlarmConfig) {
        applyConfig(transform(config).copy(enabled = true))
    }

    LaunchedEffect(Unit) {
        val perms = mutableListOf(
            Manifest.permission.BODY_SENSORS,
            Manifest.permission.ACTIVITY_RECOGNITION
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        val missing = perms.filter {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            runCatching { permLauncher.launch(missing.toTypedArray()) }
        }

        // Ensure default-enabled alarm is scheduled and synced on every open (bounded on IO so GMS stalls never block UI)
        if (config.enabled && config.targetEpochMillis <= System.currentTimeMillis()) {
            applyConfig(config)
        } else {
            scope.launch(Dispatchers.IO) {
                withTimeoutOrNull(4_000L) {
                    DataLayerSync.syncAlarmConfig(context, config)
                    lastLog?.let { DataLayerSync.syncSessionLog(context, it) }
                }
            }
        }
    }

    BackHandler(enabled = screen != WearScreen.HOME) {
        screen = WearScreen.HOME
    }

    val coreGlow by animateColorAsState(
        targetValue = if (config.enabled) SmartWakePalette.AuroraTeal else SmartWakePalette.AuroraCyan,
        animationSpec = tween(550),
        label = "ambientGlow"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    0.0f to coreGlow.copy(alpha = if (config.enabled) 0.22f else 0.11f),
                    0.55f to SmartWakePalette.DeepNight.copy(alpha = 0.65f),
                    0.92f to SmartWakePalette.PureBlack
                )
            )
    ) {
        AnimatedContent(
            targetState = screen,
            transitionSpec = {
                fadeIn(tween(200)) togetherWith fadeOut(tween(160))
            },
            label = "wearScreenTransition"
        ) { target ->
            when (target) {
                WearScreen.HOME -> HomeScreen(
                    config = config,
                    hasLog = lastLog != null,
                    onEditTime = { h, m -> updateKeepingEnabled { it.copy(hour = h, minute = m) } },
                    onToggleEnabled = { applyConfig(config.copy(enabled = !config.enabled)) },
                    onOpenSettings = { screen = WearScreen.SETTINGS },
                    onOpenLog = { screen = WearScreen.LAST_LOG }
                )

                WearScreen.SETTINGS -> SettingsScreen(
                    config = config,
                    onEditSetting = { transform -> updateKeepingEnabled(transform) },
                    onTestAlarm = {
                        val intent = Intent(context, AlarmRingingService::class.java).apply {
                            action = AlarmRingingService.ACTION_START_RINGING
                            putExtra(AlarmRingingService.EXTRA_REASON, WakeTriggerReason.LIGHT_SLEEP_DETECTED.name)
                            putExtra(AlarmRingingService.EXTRA_IS_TEST, true)
                        }
                        ContextCompat.startForegroundService(context, intent)
                    },
                    onBack = { screen = WearScreen.HOME }
                )

                WearScreen.LAST_LOG -> LastLogScreen(
                    log = lastLog,
                    onBack = { screen = WearScreen.HOME }
                )
            }
        }
    }
}

@Composable
private fun HomeScreen(
    config: AlarmConfig,
    hasLog: Boolean,
    onEditTime: (Int, Int) -> Unit,
    onToggleEnabled: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenLog: () -> Unit
) {
    val context = LocalContext.current
    var editField by remember { mutableStateOf(EditField.MINUTE) }

    val formatted = formatTimeForDevice(context, config.hour, config.minute)
    val windowStartMin = ((config.hour * 60 + config.minute) - config.windowMinutes + 1440) % 1440
    val startText = formatShortTime(context, windowStartMin / 60, windowStartMin % 60)
    val endText = formatShortTime(context, config.hour, config.minute)

    fun adjustTime(delta: Int) {
        when (editField) {
            EditField.HOUR -> onEditTime((config.hour + delta + 24) % 24, config.minute)
            EditField.MINUTE -> {
                val total = (config.hour * 60 + config.minute + delta * 5 + 1440) % 1440
                onEditTime(total / 60, total % 60)
            }
        }
    }

    Scaffold(timeText = { TimeText() }) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 26.dp, bottom = 18.dp, start = 20.dp, end = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(5.dp)
                        .background(
                            if (config.enabled) SmartWakePalette.AuroraTeal else SmartWakePalette.TextMuted,
                            CircleShape
                        )
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    text = if (config.enabled) "$startText – $endText" else "${config.windowMinutes}m window",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (config.enabled) SmartWakePalette.AuroraTeal else SmartWakePalette.TextSecondary
                )
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    GlassCircleButton(
                        onClick = { adjustTime(-1) },
                        modifier = Modifier.size(28.dp)
                    ) {
                        IconPlusMinus(isPlus = false, color = SmartWakePalette.TextSecondary, size = 11.dp)
                    }

                    Spacer(Modifier.width(10.dp))

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CleanDigitSlot(
                            value = formatted.hourText,
                            selected = editField == EditField.HOUR,
                            enabled = config.enabled,
                            onClick = { editField = EditField.HOUR }
                        )
                        Text(
                            text = ":",
                            fontSize = 26.sp,
                            fontWeight = FontWeight.Light,
                            color = SmartWakePalette.TextMuted,
                            modifier = Modifier.padding(horizontal = 2.dp, vertical = 2.dp)
                        )
                        CleanDigitSlot(
                            value = formatted.minuteText,
                            selected = editField == EditField.MINUTE,
                            enabled = config.enabled,
                            onClick = { editField = EditField.MINUTE }
                        )
                    }

                    Spacer(Modifier.width(10.dp))

                    GlassCircleButton(
                        onClick = { adjustTime(+1) },
                        modifier = Modifier.size(28.dp)
                    ) {
                        IconPlusMinus(isPlus = true, color = SmartWakePalette.TextSecondary, size = 11.dp)
                    }
                }

                if (formatted.period != null) {
                    Text(
                        text = formatted.period,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (config.enabled) SmartWakePalette.AuroraTeal else SmartWakePalette.DawnAmber,
                        letterSpacing = 1.2.sp
                    )
                }
            }

            GlassSurfaceBox(
                shape = RoundedCornerShape(50),
                accentColor = if (config.enabled) SmartWakePalette.AuroraTeal else null,
                filledAccent = config.enabled,
                onClick = onToggleEnabled,
                modifier = Modifier.height(34.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 16.dp)
                ) {
                    IconDawnBell(
                        color = if (config.enabled) SmartWakePalette.TextOnAccent else SmartWakePalette.DawnAmber,
                        size = 13.dp
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (config.enabled) "Alarm On" else "Turn On",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (config.enabled) SmartWakePalette.TextOnAccent else SmartWakePalette.TextPrimary
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                GlassCircleButton(
                    onClick = onOpenLog,
                    accentColor = if (hasLog) SmartWakePalette.DawnAmber else null,
                    modifier = Modifier.size(30.dp)
                ) {
                    IconWaveChart(
                        color = if (hasLog) SmartWakePalette.DawnAmber else SmartWakePalette.TextSecondary,
                        size = 13.dp
                    )
                }

                Spacer(Modifier.width(12.dp))

                GlassCircleButton(
                    onClick = onOpenSettings,
                    modifier = Modifier.size(30.dp)
                ) {
                    IconSliders(color = SmartWakePalette.TextSecondary, size = 13.dp)
                }
            }
        }
    }
}

@Composable
private fun CleanDigitSlot(
    value: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val activeAccent = if (enabled) SmartWakePalette.AuroraTeal else SmartWakePalette.DawnAmber
    val digitColor by animateColorAsState(
        targetValue = if (selected) activeAccent else SmartWakePalette.TextPrimary,
        animationSpec = tween(220),
        label = "digitColor"
    )

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .fluidPress(onClick = onClick, pressedScale = 0.93f)
            .padding(horizontal = 4.dp, vertical = 2.dp)
    ) {
        AnimatedContent(
            targetState = value,
            transitionSpec = {
                (slideInVertically { it / 3 } + fadeIn(tween(140))) togetherWith
                    (slideOutVertically { -it / 3 } + fadeOut(tween(120)))
            },
            label = "digitAnim"
        ) { digit ->
            Text(
                text = digit,
                fontSize = 30.sp,
                fontWeight = FontWeight.SemiBold,
                color = digitColor,
                letterSpacing = (-0.5).sp
            )
        }
        Box(
            modifier = Modifier
                .width(18.dp)
                .height(2.dp)
                .background(
                    if (selected) activeAccent.copy(alpha = 0.85f) else Color.Transparent,
                    RoundedCornerShape(50)
                )
        )
    }
}

@Composable
private fun SettingsScreen(
    config: AlarmConfig,
    onEditSetting: ((AlarmConfig) -> AlarmConfig) -> Unit,
    onTestAlarm: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val listState = rememberScalingLazyListState(initialCenterItemIndex = 1)
    val coroutineScope = rememberCoroutineScope()
    val focusRequester = remember { FocusRequester() }
    val windows = remember { listOf(15, 30, 45) }

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    Scaffold(
        timeText = { TimeText() },
        positionIndicator = { PositionIndicator(scalingLazyListState = listState) }
    ) {
        ScalingLazyColumn(
            state = listState,
            flingBehavior = ScrollableDefaults.flingBehavior(),
            autoCentering = AutoCenteringParams(itemIndex = 1),
            modifier = Modifier
                .fillMaxSize()
                .onRotaryScrollEvent { event ->
                    coroutineScope.launch {
                        listState.scrollBy(event.verticalScrollPixels)
                    }
                    true
                }
                .focusRequester(focusRequester)
                .focusable(),
            contentPadding = PaddingValues(top = 28.dp, bottom = 36.dp, start = 18.dp, end = 18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            item(key = "header") {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier.padding(bottom = 2.dp)
                ) {
                    GlassCircleButton(onClick = onBack, modifier = Modifier.size(26.dp)) {
                        IconBack(color = SmartWakePalette.TextPrimary, size = 12.dp)
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Settings",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = SmartWakePalette.TextPrimary
                    )
                }
            }

            item(key = "window") {
                val nextWin = windows[(windows.indexOf(config.windowMinutes) + 1) % windows.size]
                SettingOptionCard(
                    title = "Smart Window",
                    value = "${config.windowMinutes} minutes",
                    valueColor = SmartWakePalette.AuroraTeal,
                    onClick = { onEditSetting { it.copy(windowMinutes = nextWin) } }
                )
            }

            item(key = "sensitivity") {
                val all = Sensitivity.entries
                val nextSens = all[(all.indexOf(config.sensitivity) + 1) % all.size]
                SettingOptionCard(
                    title = "Sensitivity",
                    value = config.sensitivity.label,
                    valueColor = SmartWakePalette.DawnAmber,
                    onClick = { onEditSetting { it.copy(sensitivity = nextSens) } }
                )
            }

            item(key = "intensity") {
                val all = VibrationIntensity.entries
                val nextInt = all[(all.indexOf(config.vibrationIntensity) + 1) % all.size]
                SettingOptionCard(
                    title = "Vibration Intensity",
                    value = config.vibrationIntensity.label,
                    valueColor = SmartWakePalette.AuroraCyan,
                    onClick = {
                        onEditSetting { it.copy(vibrationIntensity = nextInt) }
                        HapticPatterns.playShortSample(context, config.vibrationPattern, nextInt)
                    }
                )
            }

            item(key = "pattern") {
                val all = VibrationPattern.entries
                val nextPat = all[(all.indexOf(config.vibrationPattern) + 1) % all.size]
                SettingOptionCard(
                    title = "Vibration Pattern",
                    value = config.vibrationPattern.label,
                    subtitle = config.vibrationPattern.subtitle,
                    valueColor = SmartWakePalette.LavenderSoft,
                    onClick = {
                        onEditSetting { it.copy(vibrationPattern = nextPat) }
                        HapticPatterns.playShortSample(context, nextPat, config.vibrationIntensity)
                    }
                )
            }

            item(key = "preview") {
                GlassSurfaceBox(
                    modifier = Modifier.fillMaxWidth(0.92f),
                    shape = RoundedCornerShape(18.dp),
                    onClick = onTestAlarm
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        IconSparkPlay(color = SmartWakePalette.AuroraTeal, size = 12.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "Preview Alarm",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = SmartWakePalette.TextPrimary
                        )
                    }
                }
            }

            val pm = context.getSystemService(PowerManager::class.java)
            if (!pm.isIgnoringBatteryOptimizations(context.packageName)) {
                item(key = "battery_opt") {
                    SettingOptionCard(
                        title = "Battery Optimization",
                        value = "Unrestricted Recommended",
                        valueColor = SmartWakePalette.DawnAmber,
                        subtitle = "Tap to prevent overnight sensor throttling",
                        onClick = {
                            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                                data = Uri.parse("package:${context.packageName}")
                            }
                            runCatching { context.startActivity(intent) }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingOptionCard(
    title: String,
    value: String,
    valueColor: Color,
    subtitle: String? = null,
    onClick: () -> Unit
) {
    GlassSurfaceBox(
        modifier = Modifier.fillMaxWidth(0.92f),
        shape = RoundedCornerShape(18.dp),
        onClick = onClick
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 9.dp)
        ) {
            Text(title, fontSize = 10.sp, color = SmartWakePalette.TextSecondary)
            Text(
                text = value,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = valueColor
            )
            if (subtitle != null) {
                Text(subtitle, fontSize = 9.sp, color = SmartWakePalette.TextMuted)
            }
        }
    }
}

@Composable
private fun LastLogScreen(
    log: WakeSessionLog?,
    onBack: () -> Unit
) {
    val context = LocalContext.current

    Scaffold(timeText = { TimeText() }) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 30.dp, bottom = 24.dp, start = 24.dp, end = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlassCircleButton(onClick = onBack, modifier = Modifier.size(26.dp)) {
                    IconBack(color = SmartWakePalette.TextPrimary, size = 12.dp)
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    "Last Wake",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = SmartWakePalette.TextPrimary
                )
            }

            if (log == null) {
                Text(
                    text = "No sessions yet.\nSleep with SmartWake tonight to see your light-sleep curve.",
                    fontSize = 11.sp,
                    color = SmartWakePalette.TextSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 8.dp)
                )
                Spacer(Modifier.height(8.dp))
            } else {
                val wokeCal = Calendar.getInstance().apply { timeInMillis = log.triggeredTimeMs }
                val targetCal = Calendar.getInstance().apply { timeInMillis = log.targetTimeMs }
                val woke = formatShortTime(context, wokeCal.get(Calendar.HOUR_OF_DAY), wokeCal.get(Calendar.MINUTE))
                val target = formatShortTime(context, targetCal.get(Calendar.HOUR_OF_DAY), targetCal.get(Calendar.MINUTE))
                val earlyMin = ((log.targetTimeMs - log.triggeredTimeMs) / 60_000L).coerceAtLeast(0L)

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = woke,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = SmartWakePalette.DawnAmber
                    )
                    Text(
                        text = if (earlyMin > 0) "${earlyMin}m before $target" else "At target $target",
                        fontSize = 10.sp,
                        color = SmartWakePalette.AuroraTeal
                    )
                }

                GlassSurfaceBox(
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp)
                ) {
                    val scores = log.epochs.filter { !it.isCalibration }.map { it.lightSleepScore }
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        if (scores.size >= 2) {
                            val maxVal = (scores.maxOrNull() ?: 1f).coerceAtLeast(1.1f)
                            val stepX = size.width / (scores.size - 1)
                            val path = Path()
                            scores.forEachIndexed { idx, s ->
                                val x = idx * stepX
                                val y = size.height * (1f - (s / maxVal).coerceIn(0f, 1f))
                                if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                            }
                            drawPath(
                                path = path,
                                brush = Brush.horizontalGradient(
                                    listOf(SmartWakePalette.AuroraTeal, SmartWakePalette.DawnAmber)
                                ),
                                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                            )
                        } else {
                            drawLine(
                                color = SmartWakePalette.TextSecondary.copy(alpha = 0.4f),
                                start = Offset(0f, size.height / 2f),
                                end = Offset(size.width, size.height / 2f),
                                strokeWidth = 1.5.dp.toPx(),
                                cap = StrokeCap.Round
                            )
                        }
                    }
                }

                val hrText = if (log.baselineHrBpm > 0f) {
                    "Base HR ${log.baselineHrBpm.toInt()} bpm"
                } else {
                    "No HR"
                }
                Text(
                    text = "$hrText • ${log.epochs.size} epochs",
                    fontSize = 10.sp,
                    color = SmartWakePalette.TextSecondary
                )
            }
        }
    }
}

