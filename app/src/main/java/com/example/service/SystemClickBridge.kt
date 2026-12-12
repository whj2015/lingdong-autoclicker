package com.example.service

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.example.data.model.ClickPoint
import com.example.data.model.ClickPreset
import com.example.data.model.ClickPulse
import com.example.data.model.DiagnosticEvent
import com.example.data.model.DiagnosticSeverity
import com.example.data.model.PresetBounds
import com.example.data.model.StarterPresets
import com.example.engine.ClickEngine
import com.example.engine.ClickEngineState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.UUID

/**
 * Process-wide coordinator shared between MainActivity/ClickerViewModel,
 * FloatingOverlayService (desktop WindowManager overlay), and AutoClickAccessibilityService
 * (no-root global GestureDescription tap dispatcher).
 */
object SystemClickBridge {
    private val bridgeScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val clickEngine = ClickEngine(bridgeScope)

    val engineState: StateFlow<ClickEngineState> = clickEngine.state

    private val _activeConfig = MutableStateFlow(StarterPresets.defaultWorkingConfig("local"))
    val activeConfig: StateFlow<ClickPreset> = _activeConfig.asStateFlow()

    private val _savedPresets = MutableStateFlow<List<ClickPreset>>(emptyList())
    val savedPresets: StateFlow<List<ClickPreset>> = _savedPresets.asStateFlow()

    private val _hasOverlayPermission = MutableStateFlow(false)
    val hasOverlayPermission: StateFlow<Boolean> = _hasOverlayPermission.asStateFlow()

    private val _isAccessibilityEnabled = MutableStateFlow(false)
    val isAccessibilityEnabled: StateFlow<Boolean> = _isAccessibilityEnabled.asStateFlow()

    private val _isOverlayRunning = MutableStateFlow(false)
    val isOverlayRunning: StateFlow<Boolean> = _isOverlayRunning.asStateFlow()

    private val _isStealthHidden = MutableStateFlow(false)
    val isStealthHidden: StateFlow<Boolean> = _isStealthHidden.asStateFlow()

    private val _panelOpacity = MutableStateFlow(0.92f)
    val panelOpacity: StateFlow<Float> = _panelOpacity.asStateFlow()

    private val _hideTargetsInStealth = MutableStateFlow(true)
    val hideTargetsInStealth: StateFlow<Boolean> = _hideTargetsInStealth.asStateFlow()

    private val _sandboxZoneHits = MutableStateFlow(mapOf("A" to 0L, "B" to 0L, "C" to 0L))
    val sandboxZoneHits: StateFlow<Map<String, Long>> = _sandboxZoneHits.asStateFlow()

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val events: SharedFlow<String> = _events.asSharedFlow()

    private val _diagnosticEvents = MutableSharedFlow<DiagnosticEvent>(extraBufferCapacity = 16)
    val diagnosticEvents: SharedFlow<DiagnosticEvent> = _diagnosticEvents.asSharedFlow()

    @Volatile
    var screenWidthPx: Int = 1080
        private set

    @Volatile
    var screenHeightPx: Int = 2400
        private set

    fun updateScreenSize(widthPx: Int, heightPx: Int) {
        if (widthPx > 0 && heightPx > 0) {
            screenWidthPx = widthPx
            screenHeightPx = heightPx
        }
    }

    fun refreshPermissions(context: Context) {
        val overlayOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Settings.canDrawOverlays(context)
        } else {
            true
        }
        val a11yOk = AutoClickAccessibilityService.isRunning() ||
            AutoClickAccessibilityService.isEnabledInSettings(context)
        _hasOverlayPermission.value = overlayOk
        _isAccessibilityEnabled.value = a11yOk
    }

    fun setOverlayRunning(running: Boolean) {
        _isOverlayRunning.value = running
    }

    fun setAccessibilityConnected(connected: Boolean) {
        _isAccessibilityEnabled.value = connected
    }

    fun setActiveConfig(preset: ClickPreset) {
        _activeConfig.value = preset
        if (engineState.value.isRunning) {
            startClicking(context = null)
        }
    }

    fun updateActiveConfig(transform: (ClickPreset) -> ClickPreset) {
        _activeConfig.update(transform)
    }

    fun setSavedPresets(list: List<ClickPreset>) {
        _savedPresets.value = list
    }

    fun setStealthHidden(hidden: Boolean) {
        _isStealthHidden.value = hidden
    }

    fun setPanelOpacity(opacity: Float) {
        _panelOpacity.value = opacity.coerceIn(0.35f, 1.0f)
    }

    fun setHideTargetsInStealth(hide: Boolean) {
        _hideTargetsInStealth.value = hide
    }

    fun addTargetPoint() {
        val current = _activeConfig.value
        if (current.points.size >= 20) {
            _events.tryEmit("最多支持添加 20 个点击点位")
            return
        }
        val nextNum = current.points.size + 1
        val newX = (0.25 + ((nextNum * 0.17) % 0.55)).coerceIn(0.15, 0.85)
        val newY = (0.25 + ((nextNum * 0.21) % 0.50)).coerceIn(0.18, 0.82)
        _activeConfig.update {
            it.copy(
                mode = com.example.data.model.ClickMode.MULTI.name,
                points = it.points + ClickPoint(newX, newY, 40L, "点位 $nextNum")
            )
        }
        if (engineState.value.isRunning) startClicking(context = null)
        _events.tryEmit("已添加点位 $nextNum")
    }

    fun removeLastTargetPoint() {
        val current = _activeConfig.value
        if (current.points.size <= 1) {
            _events.tryEmit("至少保留 1 个目标点位")
            return
        }
        val remaining = current.points.dropLast(1)
        _activeConfig.update {
            it.copy(
                mode = if (remaining.size == 1) com.example.data.model.ClickMode.SINGLE.name else it.mode,
                points = remaining
            )
        }
        if (engineState.value.isRunning) startClicking(context = null)
    }

    fun moveTargetPoint(index: Int, newXRatio: Double, newYRatio: Double) {
        _activeConfig.update { current ->
            if (index !in current.points.indices) return@update current
            val mutable = current.points.toMutableList()
            val old = mutable[index]
            mutable[index] = old.copy(
                xRatio = newXRatio.coerceIn(0.03, 0.97),
                yRatio = newYRatio.coerceIn(0.04, 0.96)
            )
            current.copy(points = mutable)
        }
    }

    fun cycleNextPreset() {
        val list = _savedPresets.value
        if (list.isEmpty()) {
            _events.tryEmit("暂无可切换的已保存方案")
            return
        }
        val currentIdx = list.indexOfFirst { it.id == _activeConfig.value.id }
        val nextPreset = list[(currentIdx + 1) % list.size]
        setActiveConfig(nextPreset)
        _events.tryEmit("已切换方案：${nextPreset.name}")
    }

    fun toggleClicking(context: Context?) {
        if (engineState.value.isRunning) {
            stopClicking()
        } else {
            startClicking(context)
        }
    }

    fun startClicking(context: Context?, requireGlobalAccessibility: Boolean = false) {
        val config = _activeConfig.value
        val a11yService = AutoClickAccessibilityService.instance

        if (requireGlobalAccessibility && a11yService == null) {
            val msg = "请先在系统设置中开启「灵动连点」无障碍服务，才能在其他应用和桌面执行点击"
            _events.tryEmit(msg)
            _diagnosticEvents.tryEmit(
                DiagnosticEvent(
                    id = UUID.randomUUID().toString(),
                    code = "ERR_ACCESSIBILITY_OFF",
                    severity = DiagnosticSeverity.ERROR,
                    category = "系统权限",
                    title = "未开启无障碍点击服务",
                    detail = msg,
                    suggestion = "点击「授权无障碍服务」前往系统无障碍列表开启「灵动连点」。"
                )
            )
            return
        }

        val err = clickEngine.start(
            preset = config,
            onClickFired = { pulse: ClickPulse ->
                // Update in-app sandbox counters
                val zone = when {
                    pulse.yRatio < 0.45f && pulse.xRatio < 0.5f -> "A"
                    pulse.yRatio < 0.45f && pulse.xRatio >= 0.5f -> "B"
                    else -> "C"
                }
                _sandboxZoneHits.update { current ->
                    current + (zone to ((current[zone] ?: 0L) + 1L))
                }

                // Dispatch real global screen tap when AccessibilityService is connected
                val service = AutoClickAccessibilityService.instance
                if (service != null) {
                    val w = screenWidthPx.coerceAtLeast(1)
                    val h = screenHeightPx.coerceAtLeast(1)
                    val tapX = (pulse.xRatio * w + pulse.offsetDxPx).coerceIn(4f, (w - 4).toFloat())
                    val tapY = (pulse.yRatio * h + pulse.offsetDyPx).coerceIn(4f, (h - 4).toFloat())
                    service.dispatchTap(
                        xPx = tapX,
                        yPx = tapY,
                        durationMs = config.pressDurationMs.coerceIn(PresetBounds.MIN_PRESS_MS, 500L)
                    )
                }
            },
            onAutoStopped = { reason ->
                _events.tryEmit(reason)
                _diagnosticEvents.tryEmit(
                    DiagnosticEvent(
                        id = UUID.randomUUID().toString(),
                        code = "ENGINE_AUTO_STOP",
                        severity = DiagnosticSeverity.INFO,
                        category = "定时控制",
                        title = "定时/定次停止已触发",
                        detail = reason,
                        suggestion = "可再次点击开始按钮启动新一轮连点。"
                    )
                )
            }
        )

        if (err != null) {
            _events.tryEmit("启动失败：$err")
            _diagnosticEvents.tryEmit(
                DiagnosticEvent(
                    id = UUID.randomUUID().toString(),
                    code = "ERR_ENGINE_PARAM",
                    severity = DiagnosticSeverity.ERROR,
                    category = "参数校验",
                    title = "无法启动连点引擎",
                    detail = err,
                    suggestion = "请调整点击间隔 (≥${PresetBounds.MIN_INTERVAL_MS}ms) 或确认至少存在 1 个点击点位。"
                )
            )
        } else if (a11yService == null && context != null) {
            _events.tryEmit("当前仅在应用内演示（开启无障碍服务后可跨应用全局点击）")
        }
    }

    fun stopClicking() {
        clickEngine.stop("已手动停止连点")
    }

    fun resetSandboxStats() {
        clickEngine.clearPulses()
        _sandboxZoneHits.value = mapOf("A" to 0L, "B" to 0L, "C" to 0L)
    }

    fun openOverlayPermissionSettings(context: Context) {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}")
            )
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    fun openAccessibilitySettings(context: Context) {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    fun startFloatingOverlay(context: Context): Boolean {
        refreshPermissions(context)
        if (!_hasOverlayPermission.value) {
            _events.tryEmit("请先授予「显示在其他应用上层」悬浮窗权限")
            _diagnosticEvents.tryEmit(
                DiagnosticEvent(
                    id = UUID.randomUUID().toString(),
                    code = "ERR_OVERLAY_PERMISSION",
                    severity = DiagnosticSeverity.ERROR,
                    category = "系统权限",
                    title = "未授予桌面悬浮窗权限",
                    detail = "Android 系统要求先开启「显示在其他应用上层」权限后，悬浮窗才能显示在桌面与游戏上方。",
                    suggestion = "已为您跳转系统设置，请开启「灵动连点」的悬浮窗开关后返回。"
                )
            )
            openOverlayPermissionSettings(context)
            return false
        }
        val intent = Intent(context, FloatingOverlayService::class.java).apply {
            action = FloatingOverlayService.ACTION_START
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(intent)
        } else {
            context.startService(intent)
        }
        return true
    }

    fun stopFloatingOverlay(context: Context) {
        stopClicking()
        val intent = Intent(context, FloatingOverlayService::class.java).apply {
            action = FloatingOverlayService.ACTION_STOP
        }
        context.startService(intent)
    }
}
