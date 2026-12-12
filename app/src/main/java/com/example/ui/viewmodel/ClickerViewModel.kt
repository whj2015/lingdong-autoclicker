package com.example.ui.viewmodel

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.data.firebase.ClickPresetRepository
import com.example.data.firebase.PresetImportResult
import com.example.data.firebase.PresetJsonCodec
import com.example.data.firebase.mapThrowableToDiagnostic
import com.example.data.local.LocalThemeStore
import com.example.data.model.ClickMode
import com.example.data.model.ClickPoint
import com.example.data.model.ClickPreset
import com.example.data.model.DiagnosticEvent
import com.example.data.model.DiagnosticSeverity
import com.example.data.model.PresetBounds
import com.example.data.model.StarterPresets
import com.example.data.model.StopMode
import com.example.data.model.ThemeMode
import com.example.data.model.UserPreferences
import com.example.data.update.GitReleaseUpdater
import com.example.data.update.UpdateCheckResult
import com.example.engine.ClickEngineState
import com.example.service.SystemClickBridge
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.math.roundToLong

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

class ClickerViewModel(
    private val repository: ClickPresetRepository?,
    private val localThemeStore: LocalThemeStore,
    val currentUserId: String?
) : ViewModel() {

    val isSignedIn: Boolean = !currentUserId.isNullOrBlank() && repository != null
    private val effectiveOwnerId: String = currentUserId?.takeIf { it.isNotBlank() } ?: "local"

    val engineState: StateFlow<ClickEngineState> = SystemClickBridge.engineState
    val activeConfig: StateFlow<ClickPreset> = SystemClickBridge.activeConfig
    val isStealthHidden: StateFlow<Boolean> = SystemClickBridge.isStealthHidden

    val hasOverlayPermission: StateFlow<Boolean> = SystemClickBridge.hasOverlayPermission
    val isAccessibilityEnabled: StateFlow<Boolean> = SystemClickBridge.isAccessibilityEnabled
    val isOverlayRunning: StateFlow<Boolean> = SystemClickBridge.isOverlayRunning

    // If signed in: observe Firestore with two-tier Flow error unwrapping.
    // If guest (not logged in): observe LocalThemeStore DataStore directly without touching Firestore.
    val presetsState: StateFlow<UiState<List<ClickPreset>>> = if (isSignedIn && repository != null && currentUserId != null) {
        repository.observePresets(currentUserId)
            .map<List<ClickPreset>, UiState<List<ClickPreset>>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing click presets", rootError)
                recordDiagnostic(
                    mapThrowableToDiagnostic(rootError, "云端同步", "实时监听配置方案")
                )
                emit(UiState.Error(rootError.message ?: "无法加载云端配置方案"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = UiState.Loading
            )
    } else {
        localThemeStore.localPresetsFlow
            .map<List<ClickPreset>, UiState<List<ClickPreset>>> { UiState.Success(it) }
            .catch { error ->
                if (error is CancellationException) throw error
                emit(UiState.Error(error.message ?: "无法读取本地配置方案"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = UiState.Loading
            )
    }

    val preferencesState: StateFlow<UiState<UserPreferences>> = if (isSignedIn && repository != null && currentUserId != null) {
        repository.observePreferences(currentUserId)
            .map<UserPreferences?, UiState<UserPreferences>> { prefs ->
                val resolved = prefs ?: StarterPresets.defaultPreferences(currentUserId)
                viewModelScope.launch {
                    localThemeStore.saveLocalPreferences(resolved)
                }
                UiState.Success(resolved)
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing user preferences", rootError)
                recordDiagnostic(
                    mapThrowableToDiagnostic(rootError, "云端同步", "读取偏好设置")
                )
                emit(UiState.Error(rootError.message ?: "无法加载偏好设置"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = UiState.Loading
            )
    } else {
        localThemeStore.localPreferencesFlow
            .map<UserPreferences, UiState<UserPreferences>> { UiState.Success(it) }
            .catch { error ->
                if (error is CancellationException) throw error
                emit(UiState.Error(error.message ?: "无法读取本地设置"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = UiState.Loading
            )
    }

    private val _diagnostics = MutableStateFlow<List<DiagnosticEvent>>(
        listOf(
            DiagnosticEvent(
                id = UUID.randomUUID().toString(),
                code = if (isSignedIn) "SYS_CLOUD_READY" else "SYS_LOCAL_READY",
                severity = DiagnosticSeverity.INFO,
                category = "引擎自检",
                title = if (isSignedIn) "桌面悬浮引擎与云端同步已就绪" else "免登录模式与桌面悬浮引擎已就绪",
                detail = if (isSignedIn) {
                    "支持桌面悬浮窗与无障碍全局手势分派，个人配置方案正实时备份至 Google 云端。"
                } else {
                    "无需登录即可使用本地配置与桌面悬浮连点；开启「悬浮窗权限」与「无障碍服务」后即可跨应用运行。"
                },
                suggestion = "可在「连点工坊」顶部一键开启桌面悬浮窗并授权无障碍手势点击。"
            )
        )
    )
    val diagnostics: StateFlow<List<DiagnosticEvent>> = _diagnostics.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    private val _showOnboarding = MutableStateFlow(false)
    val showOnboarding: StateFlow<Boolean> = _showOnboarding.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    val updateRepoSlug: StateFlow<String> = localThemeStore.updateRepoFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = GitReleaseUpdater.DEFAULT_REPO_SLUG
        )

    private val _updateCheckResult = MutableStateFlow<UpdateCheckResult>(UpdateCheckResult.Idle)
    val updateCheckResult: StateFlow<UpdateCheckResult> = _updateCheckResult.asStateFlow()

    private var hasCheckedInitialSeed = false
    private var hasSyncedOnboardingFlag = false

    init {
        initializeStorage()
        observeBridgeStreams()
    }

    private fun observeBridgeStreams() {
        viewModelScope.launch {
            SystemClickBridge.events.collect { msg ->
                showToast(msg)
            }
        }
        viewModelScope.launch {
            SystemClickBridge.diagnosticEvents.collect { event ->
                recordDiagnostic(event)
            }
        }
        viewModelScope.launch {
            presetsState.collect { state ->
                if (state is UiState.Success) {
                    SystemClickBridge.setSavedPresets(state.data)
                }
            }
        }
    }

    private fun initializeStorage() {
        viewModelScope.launch {
            localThemeStore.ensureLocalSeeded()
            if (!hasCheckedInitialSeed && isSignedIn && repository != null) {
                hasCheckedInitialSeed = true
                val seedRes = repository.seedStarterPresetsIfEmpty()
                seedRes.onSuccess { added ->
                    if (added > 0) {
                        recordDiagnostic(
                            DiagnosticEvent(
                                id = UUID.randomUUID().toString(),
                                code = "SYS_STARTER_SEEDED",
                                severity = DiagnosticSeverity.INFO,
                                category = "云端同步",
                                title = "已初始化 $added 套推荐点击方案",
                                detail = "首次登录云端空间已自动同步单点、防检测与多点循环模板。",
                                suggestion = "可在「配置方案」页面一键切换或自定义修改。"
                            )
                        )
                    }
                }.onFailure { err ->
                    recordDiagnostic(mapThrowableToDiagnostic(err, "云端同步", "初始化默认方案"))
                }
            }
        }
        viewModelScope.launch {
            preferencesState.collect { state ->
                if (state is UiState.Success) {
                    SystemClickBridge.setPanelOpacity(state.data.floatingPanelOpacity.toFloat())
                    SystemClickBridge.setHideTargetsInStealth(state.data.hideTargetsInStealth)
                    if (!hasSyncedOnboardingFlag) {
                        hasSyncedOnboardingFlag = true
                        if (!state.data.onboardingCompleted) {
                            _showOnboarding.value = true
                        }
                    }
                }
            }
        }
    }

    // --- System Permissions & Desktop Overlay Controls ---

    fun refreshSystemPermissions(context: Context) {
        SystemClickBridge.refreshPermissions(context)
    }

    fun openOverlaySettings(context: Context) {
        SystemClickBridge.openOverlayPermissionSettings(context)
    }

    fun openAccessibilitySettings(context: Context) {
        SystemClickBridge.openAccessibilitySettings(context)
    }

    fun toggleDesktopOverlay(context: Context) {
        if (SystemClickBridge.isOverlayRunning.value) {
            SystemClickBridge.stopFloatingOverlay(context)
            showToast("已关闭桌面悬浮窗")
        } else {
            val started = SystemClickBridge.startFloatingOverlay(context)
            if (started) {
                showToast("桌面悬浮窗已开启 · 切回桌面或游戏即可操作")
            }
        }
    }

    fun syncLocalPresetsToCloud() {
        val repo = repository ?: return
        val uid = currentUserId ?: return
        viewModelScope.launch {
            _isBusy.value = true
            val localList = localThemeStore.localPresetsFlow.first()
                .filter { !it.id.startsWith("local_starter_") }
            var uploaded = 0
            localList.forEach { preset ->
                val res = repo.createPreset(preset.copy(id = "", userId = uid))
                if (res.isSuccess) uploaded += 1
            }
            _isBusy.value = false
            if (uploaded > 0) {
                showToast("已将 $uploaded 套本地自定义方案备份至云端")
                recordDiagnostic(
                    DiagnosticEvent(
                        id = UUID.randomUUID().toString(),
                        code = "SYS_LOCAL_SYNCED",
                        severity = DiagnosticSeverity.INFO,
                        category = "云端同步",
                        title = "本地自定义方案已备份",
                        detail = "已将未登录时创建的 $uploaded 套方案上传至您的 Google 云端账号。",
                        suggestion = "后续在其他设备登录同一账号即可自动获取。"
                    )
                )
            } else {
                showToast("当前云端配置已同步")
            }
        }
    }

    fun consumeToast() {
        _toastMessage.value = null
    }

    fun reportAuthError(message: String) {
        showToast(message)
        recordDiagnostic(
            DiagnosticEvent(
                id = UUID.randomUUID().toString(),
                code = "ERR_GOOGLE_SIGN_IN",
                severity = DiagnosticSeverity.WARNING,
                category = "账号登录",
                title = "Google 登录未完成",
                detail = message,
                suggestion = "您仍可继续在本地免登录使用所有功能，或稍后重试登录。"
            )
        )
    }

    private fun showToast(message: String) {
        _toastMessage.value = message
    }

    fun recordDiagnostic(event: DiagnosticEvent) {
        _diagnostics.update { list -> (listOf(event) + list).take(40) }
    }

    fun clearDiagnostics() {
        _diagnostics.value = listOf(
            DiagnosticEvent(
                id = UUID.randomUUID().toString(),
                code = "SYS_LOG_CLEARED",
                severity = DiagnosticSeverity.INFO,
                category = "引擎自检",
                title = "诊断日志已清空",
                detail = "系统运行正常，无待处理的报错信息。",
                suggestion = "如有异常将自动记录在此处并提供排查建议。"
            )
        )
        showToast("已清空诊断记录")
    }

    // --- Engine Controls ---

    fun toggleClicking() {
        if (engineState.value.isRunning) {
            stopClicking()
        } else {
            startClicking()
        }
    }

    fun startClicking() {
        SystemClickBridge.startClicking(context = null, requireGlobalAccessibility = false)
    }

    fun stopClicking() {
        SystemClickBridge.stopClicking()
    }

    fun resetSandboxStats() {
        SystemClickBridge.resetSandboxStats()
        showToast("已重置测试计数")
    }

    // --- Active Config Editing ---

    fun updateIntervalMs(intervalMs: Long) {
        val clamped = intervalMs.coerceIn(PresetBounds.MIN_INTERVAL_MS, PresetBounds.MAX_INTERVAL_MS)
        if (intervalMs < PresetBounds.MIN_INTERVAL_MS) {
            recordDiagnostic(
                DiagnosticEvent(
                    id = UUID.randomUUID().toString(),
                    code = "WARN_INTERVAL_CLAMP",
                    severity = DiagnosticSeverity.WARNING,
                    category = "安全保护",
                    title = "点击间隔触发安全下限保护",
                    detail = "输入值 ${intervalMs}ms 低于系统流畅阈值，已自动限制为 ${PresetBounds.MIN_INTERVAL_MS}ms (${PresetBounds.MAX_CPS.toInt()} CPS)。",
                    suggestion = "建议将点击间隔保持在 10ms ~ 500ms 以兼顾高速响应与系统稳定。"
                )
            )
        }
        SystemClickBridge.updateActiveConfig { it.copy(intervalMs = clamped) }
        restartEngineIfRunning()
    }

    fun updateFrequencyCps(cps: Double) {
        val safeCps = cps.coerceIn(0.1, PresetBounds.MAX_CPS)
        val ms = (1000.0 / safeCps).roundToLong()
            .coerceIn(PresetBounds.MIN_INTERVAL_MS, PresetBounds.MAX_INTERVAL_MS)
        updateIntervalMs(ms)
    }

    fun updatePressDurationMs(ms: Long) {
        SystemClickBridge.updateActiveConfig {
            it.copy(pressDurationMs = ms.coerceIn(PresetBounds.MIN_PRESS_MS, PresetBounds.MAX_PRESS_MS))
        }
    }

    fun updateClickMode(mode: ClickMode) {
        SystemClickBridge.updateActiveConfig { current ->
            val points = if (mode == ClickMode.MULTI && current.points.size < 2) {
                current.points + ClickPoint(0.72, 0.56, 50L, "点位 2")
            } else {
                current.points
            }
            current.copy(mode = mode.name, points = points)
        }
        restartEngineIfRunning()
    }

    fun updateAntiDetect(enabled: Boolean) {
        SystemClickBridge.updateActiveConfig { it.copy(antiDetectEnabled = enabled) }
        restartEngineIfRunning()
    }

    fun updateRandomOffsetPx(px: Long) {
        SystemClickBridge.updateActiveConfig {
            it.copy(randomOffsetPx = px.coerceIn(PresetBounds.MIN_OFFSET_PX, PresetBounds.MAX_OFFSET_PX))
        }
        restartEngineIfRunning()
    }

    fun updateRandomJitterMs(jitterMs: Long) {
        SystemClickBridge.updateActiveConfig {
            it.copy(randomIntervalJitterMs = jitterMs.coerceIn(PresetBounds.MIN_JITTER_MS, PresetBounds.MAX_JITTER_MS))
        }
        restartEngineIfRunning()
    }

    fun updateStopMode(mode: StopMode) {
        SystemClickBridge.updateActiveConfig { it.copy(stopMode = mode.name) }
        restartEngineIfRunning()
    }

    fun updateStopDurationSec(sec: Long) {
        SystemClickBridge.updateActiveConfig {
            it.copy(stopDurationSec = sec.coerceIn(PresetBounds.MIN_STOP_SEC, PresetBounds.MAX_STOP_SEC))
        }
        restartEngineIfRunning()
    }

    fun updateStopCount(count: Long) {
        SystemClickBridge.updateActiveConfig {
            it.copy(stopCount = count.coerceIn(PresetBounds.MIN_STOP_COUNT, PresetBounds.MAX_STOP_COUNT))
        }
        restartEngineIfRunning()
    }

    fun moveTargetPoint(index: Int, newXRatio: Double, newYRatio: Double) {
        SystemClickBridge.moveTargetPoint(index, newXRatio, newYRatio)
    }

    fun addTargetPoint() {
        SystemClickBridge.addTargetPoint()
    }

    fun removeLastTargetPoint() {
        SystemClickBridge.removeLastTargetPoint()
    }

    fun applyPreset(preset: ClickPreset) {
        SystemClickBridge.setActiveConfig(preset.copy(userId = effectiveOwnerId))
        showToast("已切换方案：${preset.name}")
    }

    private fun restartEngineIfRunning() {
        if (engineState.value.isRunning) {
            startClicking()
        }
    }

    // --- Stealth Hide Mode ---

    fun setStealthHidden(hidden: Boolean) {
        SystemClickBridge.setStealthHidden(hidden)
        if (hidden) {
            showToast("已隐藏桌面控制面板 · 点击右上角恢复标签可随时呼出")
        }
    }

    // --- Preset CRUD (Local DataStore when Guest, Cloud Firestore when Signed In) ---

    fun saveActiveConfigAsPreset(name: String, description: String, overwriteExistingId: String? = null) {
        val trimmedName = name.trim()
        val candidate = activeConfig.value.copy(
            id = overwriteExistingId.orEmpty(),
            userId = effectiveOwnerId,
            name = trimmedName,
            description = description.trim()
        )
        PresetBounds.validate(candidate)?.let { errMsg ->
            showToast(errMsg)
            recordDiagnostic(
                DiagnosticEvent(
                    id = UUID.randomUUID().toString(),
                    code = "ERR_PRESET_VALIDATION",
                    severity = DiagnosticSeverity.ERROR,
                    category = "方案保存",
                    title = "方案参数未通过校验",
                    detail = errMsg,
                    suggestion = "请填写 1~60 字以内的方案名称，并检查各项参数范围。"
                )
            )
            return
        }

        viewModelScope.launch {
            _isBusy.value = true
            if (isSignedIn && repository != null) {
                val result = if (!overwriteExistingId.isNullOrBlank()) {
                    repository.updatePreset(candidate).map { overwriteExistingId }
                } else {
                    repository.createPreset(candidate)
                }
                _isBusy.value = false
                result.onSuccess { savedId ->
                    SystemClickBridge.setActiveConfig(candidate.copy(id = savedId))
                    showToast("已同步至云端：${candidate.name}")
                }.onFailure { err ->
                    val diag = mapThrowableToDiagnostic(err, "云端保存", "保存配置方案")
                    recordDiagnostic(diag)
                    showToast(diag.title)
                }
            } else {
                val savedId = if (!overwriteExistingId.isNullOrBlank()) {
                    localThemeStore.updateLocalPreset(candidate)
                    overwriteExistingId
                } else {
                    localThemeStore.createLocalPreset(candidate)
                }
                _isBusy.value = false
                SystemClickBridge.setActiveConfig(candidate.copy(id = savedId))
                showToast("已保存至本机：${candidate.name}")
            }
        }
    }

    fun duplicatePreset(preset: ClickPreset) {
        val copyName = "${preset.name} 副本".take(PresetBounds.MAX_NAME_LEN)
        val duplicate = preset.copy(id = "", userId = effectiveOwnerId, name = copyName, favorite = false)
        viewModelScope.launch {
            _isBusy.value = true
            if (isSignedIn && repository != null) {
                val res = repository.createPreset(duplicate)
                _isBusy.value = false
                res.onSuccess {
                    showToast("已复制方案：$copyName")
                }.onFailure { err ->
                    val diag = mapThrowableToDiagnostic(err, "云端保存", "复制方案")
                    recordDiagnostic(diag)
                    showToast(diag.title)
                }
            } else {
                localThemeStore.createLocalPreset(duplicate)
                _isBusy.value = false
                showToast("已复制方案：$copyName")
            }
        }
    }

    fun toggleFavoritePreset(preset: ClickPreset) {
        if (preset.id.isBlank()) return
        viewModelScope.launch {
            if (isSignedIn && repository != null) {
                repository.toggleFavorite(preset.id, !preset.favorite).onFailure { err ->
                    val diag = mapThrowableToDiagnostic(err, "云端同步", "更新收藏状态")
                    recordDiagnostic(diag)
                    showToast(diag.title)
                }
            } else {
                localThemeStore.toggleLocalFavorite(preset.id, !preset.favorite)
            }
        }
    }

    fun deletePreset(preset: ClickPreset) {
        if (preset.id.isBlank()) return
        viewModelScope.launch {
            _isBusy.value = true
            if (isSignedIn && repository != null) {
                val res = repository.deletePreset(preset.id)
                _isBusy.value = false
                res.onSuccess {
                    if (activeConfig.value.id == preset.id) {
                        SystemClickBridge.updateActiveConfig { it.copy(id = "") }
                    }
                    showToast("已删除方案：${preset.name}")
                }.onFailure { err ->
                    val diag = mapThrowableToDiagnostic(err, "云端同步", "删除方案")
                    recordDiagnostic(diag)
                    showToast(diag.title)
                }
            } else {
                localThemeStore.deleteLocalPreset(preset.id)
                _isBusy.value = false
                if (activeConfig.value.id == preset.id) {
                    SystemClickBridge.updateActiveConfig { it.copy(id = "") }
                }
                showToast("已删除本地方案：${preset.name}")
            }
        }
    }

    // --- Import & Export ---

    fun exportAllPresetsJson(): String {
        val list = (presetsState.value as? UiState.Success)?.data
            ?.takeIf { it.isNotEmpty() }
            ?: listOf(activeConfig.value)
        return PresetJsonCodec.exportPresets(list)
    }

    fun exportSinglePresetJson(preset: ClickPreset): String {
        return PresetJsonCodec.exportSinglePreset(preset)
    }

    fun importPresetsFromJson(rawJson: String) {
        when (val parsed = PresetJsonCodec.importPresets(rawJson, effectiveOwnerId)) {
            is PresetImportResult.Failure -> {
                showToast(parsed.message)
                recordDiagnostic(
                    DiagnosticEvent(
                        id = UUID.randomUUID().toString(),
                        code = parsed.code,
                        severity = DiagnosticSeverity.ERROR,
                        category = "导入配置",
                        title = "配置 JSON 导入失败",
                        detail = parsed.message,
                        suggestion = parsed.suggestion
                    )
                )
            }
            is PresetImportResult.Success -> {
                viewModelScope.launch {
                    _isBusy.value = true
                    var importedCount = 0
                    var firstFailure: Throwable? = null
                    if (isSignedIn && repository != null) {
                        parsed.presets.forEach { preset ->
                            val res = repository.createPreset(preset)
                            if (res.isSuccess) importedCount += 1
                            else if (firstFailure == null) firstFailure = res.exceptionOrNull()
                        }
                    } else {
                        parsed.presets.forEach { preset ->
                            localThemeStore.createLocalPreset(preset)
                            importedCount += 1
                        }
                    }
                    _isBusy.value = false

                    parsed.warnings.forEach { warning ->
                        recordDiagnostic(
                            DiagnosticEvent(
                                id = UUID.randomUUID().toString(),
                                code = "WARN_IMPORT_NORMALIZED",
                                severity = DiagnosticSeverity.WARNING,
                                category = "导入配置",
                                title = "导入参数已自动修正",
                                detail = warning,
                                suggestion = "建议启用该方案前确认点击间隔与靶点坐标。"
                            )
                        )
                    }

                    if (importedCount > 0) {
                        val destText = if (isSignedIn) "并同步至云端" else "至本机方案库"
                        showToast("成功导入 $importedCount 套配置$destText")
                        recordDiagnostic(
                            DiagnosticEvent(
                                id = UUID.randomUUID().toString(),
                                code = "SYS_IMPORT_OK",
                                severity = DiagnosticSeverity.INFO,
                                category = "导入配置",
                                title = "配置方案导入成功",
                                detail = "共导入 $importedCount 套方案$destText。",
                                suggestion = "可在「配置方案」列表点击立即启用。"
                            )
                        )
                    } else if (firstFailure != null) {
                        val diag = mapThrowableToDiagnostic(firstFailure!!, "导入配置", "写入云端")
                        recordDiagnostic(diag)
                        showToast(diag.title)
                    }
                }
            }
        }
    }

    // --- Preferences, Onboarding & One-Click Reset ---

    private fun currentPrefs(): UserPreferences =
        (preferencesState.value as? UiState.Success)?.data
            ?: StarterPresets.defaultPreferences(effectiveOwnerId)

    private fun persistPreferences(updated: UserPreferences, actionLabel: String) {
        viewModelScope.launch {
            localThemeStore.saveLocalPreferences(updated)
            if (isSignedIn && repository != null) {
                repository.savePreferences(updated).onFailure { err ->
                    recordDiagnostic(mapThrowableToDiagnostic(err, "偏好同步", actionLabel))
                }
            }
        }
    }

    fun updateThemeMode(mode: ThemeMode) {
        persistPreferences(currentPrefs().copy(themeMode = mode.name), "保存主题模式")
    }

    fun updateHapticFeedback(enabled: Boolean) {
        persistPreferences(currentPrefs().copy(hapticFeedback = enabled), "保存触感设置")
    }

    fun updateSoundFeedback(enabled: Boolean) {
        persistPreferences(currentPrefs().copy(soundFeedback = enabled), "保存音效设置")
    }

    fun updateFloatingPanelOpacity(opacity: Double) {
        val clamped = opacity.coerceIn(0.35, 1.0)
        SystemClickBridge.setPanelOpacity(clamped.toFloat())
        persistPreferences(currentPrefs().copy(floatingPanelOpacity = clamped), "保存面板透明度")
    }

    fun updateHideTargetsInStealth(hide: Boolean) {
        SystemClickBridge.setHideTargetsInStealth(hide)
        persistPreferences(currentPrefs().copy(hideTargetsInStealth = hide), "保存隐身设置")
    }

    fun openOnboarding() {
        _showOnboarding.value = true
    }

    fun finishOnboarding() {
        _showOnboarding.value = false
        persistPreferences(currentPrefs().copy(onboardingCompleted = true), "标记引导完成")
    }

    // --- Git Release In-App Update Checking ---

    fun saveUpdateRepo(rawInput: String): Boolean {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) {
            viewModelScope.launch { localThemeStore.saveUpdateRepo("") }
            _updateCheckResult.value = UpdateCheckResult.Idle
            showToast("已清空更新源仓库")
            return true
        }
        val spec = GitReleaseUpdater.parseRepoInput(trimmed)
        if (spec == null) {
            val err = "仓库格式无效，请输入 owner/repo 或 GitHub/Gitee 仓库链接"
            showToast(err)
            _updateCheckResult.value = UpdateCheckResult.Failure(
                code = "ERR_INVALID_GIT_REPO",
                message = err,
                suggestion = "示例：yourname/lingdong-clicker 或 https://github.com/yourname/lingdong-clicker"
            )
            return false
        }
        viewModelScope.launch {
            localThemeStore.saveUpdateRepo(spec.normalizedInput)
        }
        return true
    }

    fun checkForUpdates(repoInputOverride: String? = null) {
        val candidate = repoInputOverride?.trim() ?: updateRepoSlug.value.trim()
        if (candidate.isEmpty()) {
            val msg = "请先设置 Git 更新仓库地址（如 owner/repo）"
            _updateCheckResult.value = UpdateCheckResult.Failure(
                code = "ERR_UPDATE_NO_REPO",
                message = msg,
                suggestion = "在下方输入框填写公开的 GitHub 或 Gitee 仓库地址后，再点击检查更新。"
            )
            showToast(msg)
            return
        }
        val spec = GitReleaseUpdater.parseRepoInput(candidate)
        if (spec == null) {
            val msg = "Git 仓库地址格式无效"
            _updateCheckResult.value = UpdateCheckResult.Failure(
                code = "ERR_INVALID_GIT_REPO",
                message = msg,
                suggestion = "支持 owner/repo、https://github.com/owner/repo 或 https://gitee.com/owner/repo。"
            )
            showToast(msg)
            return
        }

        viewModelScope.launch {
            localThemeStore.saveUpdateRepo(spec.normalizedInput)
            _updateCheckResult.value = UpdateCheckResult.Checking
            val result = GitReleaseUpdater.fetchLatestRelease(
                rawRepo = spec.normalizedInput,
                currentVersionName = BuildConfig.VERSION_NAME
            )
            _updateCheckResult.value = result
            when (result) {
                is UpdateCheckResult.UpdateAvailable -> {
                    recordDiagnostic(
                        DiagnosticEvent(
                            id = UUID.randomUUID().toString(),
                            code = "SYS_UPDATE_FOUND",
                            severity = DiagnosticSeverity.INFO,
                            category = "版本更新",
                            title = "检测到新版本 ${result.release.tagName}",
                            detail = "当前版本 v${result.currentVersion}，${result.release.provider.label} 最新版本为 ${result.release.tagName}。",
                            suggestion = "已在弹窗提示下载更新，或前往 Release 页面获取安装包。"
                        )
                    )
                }
                is UpdateCheckResult.UpToDate -> {
                    val latestNote = result.release?.tagName?.let { "（云端最新 $it）" }.orEmpty()
                    showToast("当前已是最新版本 v${result.currentVersion}$latestNote")
                    recordDiagnostic(
                        DiagnosticEvent(
                            id = UUID.randomUUID().toString(),
                            code = "SYS_UP_TO_DATE",
                            severity = DiagnosticSeverity.INFO,
                            category = "版本更新",
                            title = "已是最新版本 v${result.currentVersion}",
                            detail = "已从 ${spec.provider.label} (${spec.owner}/${spec.repo}) 校验最新 Release。",
                            suggestion = "无需更新。"
                        )
                    )
                }
                is UpdateCheckResult.Failure -> {
                    showToast(result.message)
                    recordDiagnostic(
                        DiagnosticEvent(
                            id = UUID.randomUUID().toString(),
                            code = result.code,
                            severity = DiagnosticSeverity.WARNING,
                            category = "版本更新",
                            title = result.message,
                            detail = "仓库：${spec.normalizedInput}",
                            suggestion = result.suggestion
                        )
                    )
                }
                else -> Unit
            }
        }
    }

    fun dismissUpdateDialog() {
        if (_updateCheckResult.value is UpdateCheckResult.UpdateAvailable) {
            _updateCheckResult.value = UpdateCheckResult.Idle
        }
    }

    fun restoreAllDefaults(resetPresetsToo: Boolean) {
        stopClicking()
        SystemClickBridge.setActiveConfig(StarterPresets.defaultWorkingConfig(effectiveOwnerId))
        SystemClickBridge.setStealthHidden(false)
        SystemClickBridge.resetSandboxStats()

        viewModelScope.launch {
            _isBusy.value = true
            localThemeStore.restoreLocalDefaults(resetPresetsToo = resetPresetsToo)
            if (isSignedIn && repository != null) {
                val res = repository.restoreAllDefaults(keepExistingPresets = !resetPresetsToo)
                _isBusy.value = false
                res.onSuccess {
                    showToast("已一键恢复所有默认设置")
                    recordDiagnostic(
                        DiagnosticEvent(
                            id = UUID.randomUUID().toString(),
                            code = "SYS_FACTORY_RESET",
                            severity = DiagnosticSeverity.INFO,
                            category = "系统重置",
                            title = "已恢复全部默认参数",
                            detail = if (resetPresetsToo) "已重置所有参数、主题外观及云端推荐方案。" else "已重置当前运行参数与界面偏好，保留您的自定义云端方案。",
                            suggestion = "可随时点击「重播配置引导动画」快速上手。"
                        )
                    )
                }.onFailure { err ->
                    val diag = mapThrowableToDiagnostic(err, "系统重置", "恢复默认设置")
                    recordDiagnostic(diag)
                    showToast(diag.title)
                }
            } else {
                _isBusy.value = false
                showToast("已一键恢复所有默认设置")
                recordDiagnostic(
                    DiagnosticEvent(
                        id = UUID.randomUUID().toString(),
                        code = "SYS_FACTORY_RESET",
                        severity = DiagnosticSeverity.INFO,
                        category = "系统重置",
                        title = "已恢复全部默认参数",
                        detail = if (resetPresetsToo) "已重置所有参数、主题外观及本地推荐方案。" else "已重置当前运行参数与界面偏好，保留您的自定义方案。",
                        suggestion = "可随时点击「重播配置引导动画」快速上手。"
                    )
                )
            }
        }
    }

    fun buildDiagnosticReport(): String {
        val sb = StringBuilder()
        val current = activeConfig.value
        sb.appendLine("=== 灵动连点 诊断反馈报告 ===")
        sb.appendLine("模式: 无 Root 全局悬浮窗 + AccessibilityService 手势分派")
        sb.appendLine("权限状态: 悬浮窗=${hasOverlayPermission.value}, 无障碍=${isAccessibilityEnabled.value}, 桌面悬浮服务=${isOverlayRunning.value}")
        sb.appendLine("账号状态: ${if (isSignedIn) "已登录云端 (${currentUserId?.take(8)}***)" else "免登录本地模式"}")
        sb.appendLine("当前配置: ${current.name} | ${current.intervalMs}ms | 点位=${current.points.size}")
        sb.appendLine("引擎状态: running=${engineState.value.isRunning}, totalClicks=${engineState.value.totalClicks}")
        sb.appendLine("--- 最近事件日志 (${_diagnostics.value.size}) ---")
        _diagnostics.value.take(15).forEach { ev ->
            sb.appendLine("[${ev.severity.label}][${ev.code}][${ev.category}] ${ev.title}: ${ev.detail}")
        }
        return sb.toString()
    }

    private companion object {
        const val TAG = "ClickerViewModel"
        const val STOP_TIMEOUT_MILLIS = 5000L
    }
}
