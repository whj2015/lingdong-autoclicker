package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.data.model.ClickMode
import com.example.data.model.ClickPreset
import com.example.data.model.StopMode
import com.example.data.model.UserPreferences
import com.example.engine.ClickEngineState
import com.example.ui.theme.JetBrainsMonoFontFamily
import java.util.Locale
import kotlin.math.roundToLong

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StudioScreen(
    activeConfig: ClickPreset,
    engineState: ClickEngineState,
    isStealthHidden: Boolean,
    preferences: UserPreferences,
    savedPresets: List<ClickPreset>,
    isSignedIn: Boolean,
    hasOverlayPermission: Boolean,
    isAccessibilityEnabled: Boolean,
    isOverlayRunning: Boolean,
    onOpenOverlaySettings: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onToggleDesktopOverlay: () -> Unit,
    onToggleRunning: () -> Unit,
    onResetStats: () -> Unit,
    onUpdateMode: (ClickMode) -> Unit,
    onUpdateIntervalMs: (Long) -> Unit,
    onUpdateFrequencyCps: (Double) -> Unit,
    onUpdatePressDurationMs: (Long) -> Unit,
    onUpdateAntiDetect: (Boolean) -> Unit,
    onUpdateRandomOffsetPx: (Long) -> Unit,
    onUpdateRandomJitterMs: (Long) -> Unit,
    onUpdateStopMode: (StopMode) -> Unit,
    onUpdateStopDurationSec: (Long) -> Unit,
    onUpdateStopCount: (Long) -> Unit,
    onAddPoint: () -> Unit,
    onRemovePoint: () -> Unit,
    onSetStealthHidden: (Boolean) -> Unit,
    onSaveAsPreset: (String, String, String?) -> Unit,
    onOpenGuide: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    var showSaveDialog by remember { mutableStateOf(false) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        // Proceed starting desktop overlay regardless of notification grant so service stays usable
        onToggleDesktopOverlay()
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. Top Header & Status Bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(
                                    if (engineState.isRunning) MaterialTheme.colorScheme.secondary
                                    else MaterialTheme.colorScheme.primary
                                )
                        )
                        Text(
                            text = if (engineState.isRunning) {
                                stringResource(R.string.studio_status_running)
                            } else {
                                stringResource(R.string.studio_status_idle)
                            },
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onBackground,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text(
                        text = "当前方案：${activeConfig.name} · 共 ${savedPresets.size} 套${if (isSignedIn) "云端" else "本地"}方案",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (isOverlayRunning) {
                        IconButton(
                            onClick = { onSetStealthHidden(!isStealthHidden) },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("studio_top_stealth_toggle")
                        ) {
                            Icon(
                                imageVector = if (isStealthHidden) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                                contentDescription = stringResource(R.string.studio_stealth_hide),
                                tint = if (isStealthHidden) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    IconButton(
                        onClick = onOpenGuide,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("studio_guide_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.HelpOutline,
                            contentDescription = stringResource(R.string.studio_quick_guide),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // 1.5 Desktop Floating Overlay & Global Accessibility Card
            DesktopOverlayControlCard(
                hasOverlayPermission = hasOverlayPermission,
                isAccessibilityEnabled = isAccessibilityEnabled,
                isOverlayRunning = isOverlayRunning,
                onOpenOverlaySettings = onOpenOverlaySettings,
                onOpenAccessibilitySettings = onOpenAccessibilitySettings,
                onToggleDesktopOverlay = {
                    if (!isOverlayRunning &&
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.POST_NOTIFICATIONS
                        ) != PackageManager.PERMISSION_GRANTED
                    ) {
                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        onToggleDesktopOverlay()
                    }
                }
            )

            // 2. Live Telemetry Strip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TelemetryMetricCard(
                    label = "实时频率",
                    value = String.format(Locale.US, "%.1f", if (engineState.isRunning) engineState.actualCps else activeConfig.targetCps),
                    unit = "CPS",
                    accent = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
                TelemetryMetricCard(
                    label = "累计点击",
                    value = engineState.totalClicks.toString(),
                    unit = if (activeConfig.stopModeEnum == StopMode.COUNT) "/${activeConfig.stopCount}" else "次",
                    accent = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.weight(1f)
                )
                TelemetryMetricCard(
                    label = if (activeConfig.stopModeEnum == StopMode.TIMER) "剩余定时" else "偏移抖动",
                    value = if (activeConfig.stopModeEnum == StopMode.TIMER) {
                        "${engineState.remainingTimerSec ?: activeConfig.stopDurationSec}s"
                    } else if (activeConfig.antiDetectEnabled) {
                        "±${activeConfig.randomOffsetPx}px"
                    } else {
                        "关闭"
                    },
                    unit = if (activeConfig.stopModeEnum == StopMode.TIMER) "倒计时" else "防检测",
                    accent = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.weight(1f)
                )
            }

            // Primary Action Row (Start/Stop + Save Preset + Reset Counter)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = {
                        if (preferences.hapticFeedback) {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        }
                        onToggleRunning()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (engineState.isRunning) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                        contentColor = if (engineState.isRunning) {
                            MaterialTheme.colorScheme.onError
                        } else {
                            MaterialTheme.colorScheme.onPrimary
                        }
                    ),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .weight(1.6f)
                        .height(52.dp)
                        .testTag("studio_primary_start_stop_button")
                ) {
                    Icon(
                        imageVector = if (engineState.isRunning) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                        contentDescription = null
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (engineState.isRunning) stringResource(R.string.studio_stop) else stringResource(R.string.studio_start),
                        style = MaterialTheme.typography.labelLarge
                    )
                }

                OutlinedButton(
                    onClick = { showSaveDialog = true },
                    shape = RoundedCornerShape(16.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                        .testTag("studio_save_preset_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.BookmarkAdd,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("保存方案")
                }

                IconButton(
                    onClick = onResetStats,
                    modifier = Modifier
                        .size(52.dp)
                        .testTag("studio_reset_stats_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "重置测试计数",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // 4. Mode & Frequency / Interval Card
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                shape = RoundedCornerShape(20.dp)
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Speed,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "点击模式与频率控制",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                text = "${activeConfig.intervalMs} ms · ${String.format(Locale.US, "%.1f", activeConfig.targetCps)} CPS",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    // Single vs Multi Mode Chips + Target Point Count Controls
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ClickMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = activeConfig.clickModeEnum == mode,
                                    onClick = { onUpdateMode(mode) },
                                    label = { Text(mode.displayName) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.TouchApp,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    },
                                    modifier = Modifier.testTag("mode_chip_${mode.name.lowercase()}")
                                )
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            IconButton(
                                onClick = onRemovePoint,
                                enabled = activeConfig.points.size > 1,
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Remove,
                                    contentDescription = stringResource(R.string.studio_remove_point),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Text(
                                text = "${activeConfig.points.size}点",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            IconButton(
                                onClick = onAddPoint,
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = stringResource(R.string.studio_add_point),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }

                    // Quick Cadence Presets
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val quickIntervals = listOf(
                            5L to "200 CPS",
                            10L to "100 CPS",
                            20L to "50 CPS",
                            50L to "20 CPS",
                            100L to "10 CPS",
                            250L to "4 CPS",
                            500L to "2 CPS",
                            1000L to "1 CPS"
                        )
                        quickIntervals.forEach { (ms, label) ->
                            FilterChip(
                                selected = activeConfig.intervalMs == ms,
                                onClick = { onUpdateIntervalMs(ms) },
                                label = { Text("${ms}ms ($label)", style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }

                    // Interval Slider (5ms - 2000ms)
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = stringResource(R.string.param_interval_ms),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "${activeConfig.intervalMs} ms",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Slider(
                            value = activeConfig.intervalMs.coerceIn(5L, 2000L).toFloat(),
                            onValueChange = { onUpdateIntervalMs(it.roundToLong()) },
                            valueRange = 5f..2000f,
                            modifier = Modifier.testTag("interval_ms_slider")
                        )
                    }

                    // Frequency (CPS) Sync Slider (0.5 - 200.0 CPS)
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = stringResource(R.string.param_frequency_cps),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "${String.format(Locale.US, "%.1f", activeConfig.targetCps)} 次/秒",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                        Slider(
                            value = activeConfig.targetCps.toFloat().coerceIn(0.5f, 200f),
                            onValueChange = { onUpdateFrequencyCps(it.toDouble()) },
                            valueRange = 0.5f..200f,
                            modifier = Modifier.testTag("frequency_cps_slider")
                        )
                        if (activeConfig.targetCps > 60.0) {
                            Text(
                                text = "超高速提示：实际生效速率受手机刷新率与无障碍通道限制，建议将单次按压调至 5~10ms 减少手势重叠。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                        }
                    }

                    // Press Duration Slider (5ms - 300ms)
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = stringResource(R.string.param_press_duration),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "${activeConfig.pressDurationMs} ms",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Slider(
                            value = activeConfig.pressDurationMs.coerceIn(5L, 300L).toFloat(),
                            onValueChange = { onUpdatePressDurationMs(it.roundToLong()) },
                            valueRange = 5f..300f
                        )
                    }
                }
            }

            // 5. Anti-Detection Randomization Card
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                shape = RoundedCornerShape(20.dp)
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Security,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary
                            )
                            Column {
                                Text(
                                    text = stringResource(R.string.param_anti_detect),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "随机微调点击落点与时间间隔，降低机械规律特征",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Switch(
                            checked = activeConfig.antiDetectEnabled,
                            onCheckedChange = onUpdateAntiDetect,
                            modifier = Modifier.testTag("anti_detect_switch")
                        )
                    }

                    AnimatedVisibility(visible = activeConfig.antiDetectEnabled) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Column {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = stringResource(R.string.param_offset_radius),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = "±${activeConfig.randomOffsetPx} px",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.secondary
                                    )
                                }
                                Slider(
                                    value = activeConfig.randomOffsetPx.toFloat(),
                                    onValueChange = { onUpdateRandomOffsetPx(it.roundToLong()) },
                                    valueRange = 0f..120f,
                                    modifier = Modifier.testTag("random_offset_slider")
                                )
                            }

                            Column {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = stringResource(R.string.param_interval_jitter),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = "±${activeConfig.randomIntervalJitterMs} ms",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.tertiary
                                    )
                                }
                                Slider(
                                    value = activeConfig.randomIntervalJitterMs.coerceIn(0L, 500L).toFloat(),
                                    onValueChange = { onUpdateRandomJitterMs(it.roundToLong()) },
                                    valueRange = 0f..500f,
                                    modifier = Modifier.testTag("random_jitter_slider")
                                )
                            }
                        }
                    }
                }
            }

            // 6. Auto-Stop Timer / Count Card
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                shape = RoundedCornerShape(20.dp)
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Timer,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary
                        )
                        Text(
                            text = stringResource(R.string.param_stop_mode),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        StopMode.entries.forEach { stopMode ->
                            FilterChip(
                                selected = activeConfig.stopModeEnum == stopMode,
                                onClick = { onUpdateStopMode(stopMode) },
                                label = { Text(stopMode.displayName) },
                                modifier = Modifier.testTag("stop_mode_${stopMode.name.lowercase()}")
                            )
                        }
                    }

                    when (activeConfig.stopModeEnum) {
                        StopMode.INFINITE -> {
                            Text(
                                text = "将持续执行连点直至您手动点击停止按钮。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        StopMode.TIMER -> {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(15L to "15秒", 30L to "30秒", 60L to "1分钟", 300L to "5分钟", 900L to "15分钟").forEach { (sec, label) ->
                                    FilterChip(
                                        selected = activeConfig.stopDurationSec == sec,
                                        onClick = { onUpdateStopDurationSec(sec) },
                                        label = { Text(label) }
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("定时倒计时", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("${activeConfig.stopDurationSec} 秒", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary)
                            }
                            Slider(
                                value = activeConfig.stopDurationSec.coerceIn(5L, 600L).toFloat(),
                                onValueChange = { onUpdateStopDurationSec(it.roundToLong()) },
                                valueRange = 5f..600f
                            )
                        }
                        StopMode.COUNT -> {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(50L, 100L, 200L, 500L, 1000L).forEach { cnt ->
                                    FilterChip(
                                        selected = activeConfig.stopCount == cnt,
                                        onClick = { onUpdateStopCount(cnt) },
                                        label = { Text("${cnt}次") }
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("目标点击次数", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("${activeConfig.stopCount} 次", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary)
                            }
                            Slider(
                                value = activeConfig.stopCount.coerceIn(10L, 2000L).toFloat(),
                                onValueChange = { onUpdateStopCount(it.roundToLong()) },
                                valueRange = 10f..2000f
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }

    if (showSaveDialog) {
        SavePresetDialog(
            initialName = activeConfig.name,
            initialDescription = activeConfig.description,
            existingPresetId = activeConfig.id.takeIf { it.isNotBlank() },
            isSignedIn = isSignedIn,
            onDismiss = { showSaveDialog = false },
            onSave = { name, desc, overwriteId ->
                showSaveDialog = false
                onSaveAsPreset(name, desc, overwriteId)
            }
        )
    }
}

@Composable
private fun DesktopOverlayControlCard(
    hasOverlayPermission: Boolean,
    isAccessibilityEnabled: Boolean,
    isOverlayRunning: Boolean,
    onOpenOverlaySettings: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onToggleDesktopOverlay: () -> Unit
) {
    val allGranted = hasOverlayPermission && isAccessibilityEnabled
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (isOverlayRunning) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
            }
        ),
        border = BorderStroke(
            width = 1.dp,
            color = if (isOverlayRunning) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
            }
        ),
        shape = RoundedCornerShape(20.dp)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PictureInPictureAlt,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "桌面悬浮窗 & 全局点击授权",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Surface(
                    color = if (isOverlayRunning) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainer
                    },
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = if (isOverlayRunning) "悬浮窗运行中" else "未开启桌面悬浮",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isOverlayRunning) {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            PermissionStatusRow(
                icon = Icons.Rounded.Layers,
                title = "桌面悬浮窗权限",
                subtitle = if (hasOverlayPermission) "已授权：悬浮栏可显示在桌面及其他应用上层" else "需开启「显示在其他应用上层」才能在桌面悬浮",
                granted = hasOverlayPermission,
                actionLabel = "去授权",
                testTag = "grant_overlay_permission_button",
                onAction = onOpenOverlaySettings
            )

            PermissionStatusRow(
                icon = Icons.Rounded.AccessibilityNew,
                title = "无障碍手势点击服务",
                subtitle = if (isAccessibilityEnabled) "已开启：支持跨应用与桌面真实触控点击" else "需在系统无障碍列表开启「灵动连点」执行全局点击",
                granted = isAccessibilityEnabled,
                actionLabel = "去开启",
                testTag = "grant_accessibility_button",
                onAction = onOpenAccessibilitySettings
            )

            Button(
                onClick = onToggleDesktopOverlay,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isOverlayRunning) {
                        MaterialTheme.colorScheme.errorContainer
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                    contentColor = if (isOverlayRunning) {
                        MaterialTheme.colorScheme.onErrorContainer
                    } else {
                        MaterialTheme.colorScheme.onPrimary
                    }
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("toggle_desktop_overlay_button")
            ) {
                Icon(
                    imageVector = if (isOverlayRunning) Icons.Rounded.Stop else Icons.Rounded.PictureInPictureAlt,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (isOverlayRunning) {
                        "关闭桌面悬浮窗"
                    } else if (!hasOverlayPermission) {
                        "先授权悬浮窗权限并开启"
                    } else {
                        "开启桌面悬浮窗（切至桌面/游戏可用）"
                    },
                    style = MaterialTheme.typography.labelLarge
                )
            }

            if (allGranted) {
                Text(
                    text = "已就绪：开启后可直接切回桌面或打开应用，拖动悬浮数字靶点并使用悬浮栏启停连点；双击悬浮框顶部「≡ 灵动」可随时切回应用。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun PermissionStatusRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    granted: Boolean,
    actionLabel: String,
    testTag: String,
    onAction: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = if (granted) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = if (granted) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.size(18.dp)
            )
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (!granted) {
            OutlinedButton(
                onClick = onAction,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .height(36.dp)
                    .testTag(testTag)
            ) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(14.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text(actionLabel, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun TelemetryMetricCard(
    label: String,
    value: String,
    unit: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = value,
                    style = MaterialTheme.typography.titleLarge.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = accent,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
                Text(
                    text = unit,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 2.dp)
                )
            }
        }
    }
}

@Composable
fun SavePresetDialog(
    initialName: String,
    initialDescription: String,
    existingPresetId: String?,
    isSignedIn: Boolean = false,
    onDismiss: () -> Unit,
    onSave: (name: String, description: String, overwriteId: String?) -> Unit
) {
    var name by remember { mutableStateOf(initialName) }
    var description by remember { mutableStateOf(initialDescription) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isSignedIn) "保存配置方案至云端" else "保存配置方案至本机") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { if (it.length <= 60) name = it },
                    label = { Text("方案名称") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("save_preset_name_input")
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { if (it.length <= 200) description = it },
                    label = { Text("场景备注（可选）") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!existingPresetId.isNullOrBlank()) {
                    TextButton(
                        onClick = { onSave(name, description, existingPresetId) },
                        enabled = name.isNotBlank()
                    ) {
                        Text("覆盖当前")
                    }
                }
                Button(
                    onClick = { onSave(name, description, null) },
                    enabled = name.isNotBlank(),
                    modifier = Modifier.testTag("save_preset_confirm_button")
                ) {
                    Text("另存新方案")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}
