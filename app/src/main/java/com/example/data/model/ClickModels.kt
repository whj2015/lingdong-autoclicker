package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class ClickMode(val displayName: String) {
    SINGLE("单点连击"),
    MULTI("多点循环");

    companion object {
        fun fromRaw(raw: String?): ClickMode =
            entries.firstOrNull { it.name == raw } ?: SINGLE
    }
}

enum class StopMode(val displayName: String) {
    INFINITE("手动停止"),
    TIMER("定时倒计时"),
    COUNT("定次停止");

    companion object {
        fun fromRaw(raw: String?): StopMode =
            entries.firstOrNull { it.name == raw } ?: INFINITE
    }
}

enum class ThemeMode(val displayName: String) {
    SYSTEM("跟随系统"),
    DARK("深色模式"),
    LIGHT("浅色模式");

    companion object {
        fun fromRaw(raw: String?): ThemeMode =
            entries.firstOrNull { it.name == raw } ?: SYSTEM
    }
}

enum class DiagnosticSeverity(val label: String) {
    INFO("正常"),
    WARNING("警告"),
    ERROR("报错")
}

data class DiagnosticEvent(
    val id: String,
    val code: String,
    val severity: DiagnosticSeverity,
    val category: String,
    val title: String,
    val detail: String,
    val suggestion: String,
    val timestampMs: Long = System.currentTimeMillis()
)

data class ClickPulse(
    val id: Long,
    val xRatio: Float,
    val yRatio: Float,
    val pointIndex: Int,
    val offsetDxPx: Float,
    val offsetDyPx: Float,
    val actualIntervalMs: Long,
    val timestampMs: Long
)

@Keep
@IgnoreExtraProperties
data class ClickPoint(
    val xRatio: Double = 0.5,
    val yRatio: Double = 0.5,
    val delayMs: Long = 0L,
    val label: String = "点位 1"
) {
    fun toFirestoreMap(): Map<String, Any> = mapOf(
        "xRatio" to xRatio.coerceIn(0.0, 1.0),
        "yRatio" to yRatio.coerceIn(0.0, 1.0),
        "delayMs" to delayMs.coerceIn(0L, 60000L),
        "label" to label.trim().ifEmpty { "点位" }.take(24)
    )
}

@Keep
@IgnoreExtraProperties
data class ClickPreset(
    @DocumentId val id: String = "",
    val userId: String = "",
    val name: String = "默认连点方案",
    val description: String = "",
    val mode: String = ClickMode.SINGLE.name,
    val intervalMs: Long = 100L,
    val pressDurationMs: Long = 35L,
    val randomOffsetPx: Long = 12L,
    val randomIntervalJitterMs: Long = 15L,
    val stopMode: String = StopMode.INFINITE.name,
    val stopDurationSec: Long = 60L,
    val stopCount: Long = 200L,
    val antiDetectEnabled: Boolean = true,
    val favorite: Boolean = false,
    val points: List<ClickPoint> = listOf(ClickPoint(0.5, 0.5, 0L, "点位 1")),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val clickModeEnum: ClickMode get() = ClickMode.fromRaw(mode)
    val stopModeEnum: StopMode get() = StopMode.fromRaw(stopMode)
    val targetCps: Double get() = 1000.0 / intervalMs.coerceAtLeast(PresetBounds.MIN_INTERVAL_MS).toDouble()
}

@Keep
@IgnoreExtraProperties
data class UserPreferences(
    @DocumentId val id: String = "default",
    val userId: String = "",
    val themeMode: String = ThemeMode.SYSTEM.name,
    val hapticFeedback: Boolean = true,
    val soundFeedback: Boolean = false,
    val onboardingCompleted: Boolean = false,
    val floatingPanelOpacity: Double = 0.92,
    val hideTargetsInStealth: Boolean = true,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val themeModeEnum: ThemeMode get() = ThemeMode.fromRaw(themeMode)
}

object PresetBounds {
    const val MIN_INTERVAL_MS = 5L
    const val MAX_INTERVAL_MS = 60_000L
    const val MAX_CPS = 200.0
    const val MIN_PRESS_MS = 5L
    const val MAX_PRESS_MS = 2_000L
    const val MIN_OFFSET_PX = 0L
    const val MAX_OFFSET_PX = 120L
    const val MIN_JITTER_MS = 0L
    const val MAX_JITTER_MS = 5_000L
    const val MIN_STOP_SEC = 1L
    const val MAX_STOP_SEC = 86_400L
    const val MIN_STOP_COUNT = 1L
    const val MAX_STOP_COUNT = 1_000_000L
    const val MAX_POINTS = 20
    const val MAX_NAME_LEN = 60
    const val MAX_DESC_LEN = 200

    fun validate(preset: ClickPreset): String? {
        val trimmedName = preset.name.trim()
        if (trimmedName.isEmpty() || trimmedName.length > MAX_NAME_LEN) {
            return "方案名称长度需在 1 ~ $MAX_NAME_LEN 个字符之间"
        }
        if (preset.description.length > MAX_DESC_LEN) {
            return "方案备注长度不能超过 $MAX_DESC_LEN 个字符"
        }
        if (preset.intervalMs !in MIN_INTERVAL_MS..MAX_INTERVAL_MS) {
            return "点击间隔必须在 ${MIN_INTERVAL_MS}ms ~ ${MAX_INTERVAL_MS}ms 安全范围内"
        }
        if (preset.pressDurationMs !in MIN_PRESS_MS..MAX_PRESS_MS) {
            return "按压时长必须在 ${MIN_PRESS_MS}ms ~ ${MAX_PRESS_MS}ms 范围内"
        }
        if (preset.randomOffsetPx !in MIN_OFFSET_PX..MAX_OFFSET_PX) {
            return "防检测偏移半径必须在 $MIN_OFFSET_PX ~ ${MAX_OFFSET_PX}px 范围内"
        }
        if (preset.randomIntervalJitterMs !in MIN_JITTER_MS..MAX_JITTER_MS) {
            return "随机时间抖动必须在 $MIN_JITTER_MS ~ ${MAX_JITTER_MS}ms 范围内"
        }
        if (preset.stopDurationSec !in MIN_STOP_SEC..MAX_STOP_SEC) {
            return "定时停止时长需在 1 秒 ~ 24 小时之间"
        }
        if (preset.stopCount !in MIN_STOP_COUNT..MAX_STOP_COUNT) {
            return "定次停止次数需在 1 ~ 1,000,000 次之间"
        }
        if (preset.points.isEmpty() || preset.points.size > MAX_POINTS) {
            return "点击目标点位数量需在 1 ~ $MAX_POINTS 个之间"
        }
        return null
    }
}

object StarterPresets {
    fun defaultWorkingConfig(userId: String = ""): ClickPreset = ClickPreset(
        userId = userId,
        name = "防检测均衡连点",
        description = "10 次/秒稳定频率，开启防检测随机偏移与时间抖动",
        mode = ClickMode.SINGLE.name,
        intervalMs = 100L,
        pressDurationMs = 35L,
        randomOffsetPx = 14L,
        randomIntervalJitterMs = 18L,
        stopMode = StopMode.INFINITE.name,
        stopDurationSec = 60L,
        stopCount = 200L,
        antiDetectEnabled = true,
        favorite = true,
        points = listOf(ClickPoint(0.5, 0.48, 0L, "点位 1"))
    )

    fun starterBundle(userId: String): List<ClickPreset> = listOf(
        defaultWorkingConfig(userId),
        ClickPreset(
            userId = userId,
            name = "极速高频单点",
            description = "25 次/秒极速响应，适合连击测试与定时 30 秒停止",
            mode = ClickMode.SINGLE.name,
            intervalMs = 40L,
            pressDurationMs = 20L,
            randomOffsetPx = 6L,
            randomIntervalJitterMs = 8L,
            stopMode = StopMode.TIMER.name,
            stopDurationSec = 30L,
            stopCount = 500L,
            antiDetectEnabled = true,
            favorite = false,
            points = listOf(ClickPoint(0.5, 0.5, 0L, "高频靶点"))
        ),
        ClickPreset(
            userId = userId,
            name = "三点循环脚本",
            description = "按顺序依次点击 3 个坐标点并自动在 150 次后停止",
            mode = ClickMode.MULTI.name,
            intervalMs = 220L,
            pressDurationMs = 45L,
            randomOffsetPx = 18L,
            randomIntervalJitterMs = 35L,
            stopMode = StopMode.COUNT.name,
            stopDurationSec = 120L,
            stopCount = 150L,
            antiDetectEnabled = true,
            favorite = true,
            points = listOf(
                ClickPoint(0.28, 0.36, 0L, "点位 1"),
                ClickPoint(0.72, 0.42, 60L, "点位 2"),
                ClickPoint(0.50, 0.68, 80L, "点位 3")
            )
        )
    )

    fun defaultPreferences(userId: String = ""): UserPreferences = UserPreferences(
        id = "default",
        userId = userId,
        themeMode = ThemeMode.SYSTEM.name,
        hapticFeedback = true,
        soundFeedback = false,
        onboardingCompleted = false,
        floatingPanelOpacity = 0.92,
        hideTargetsInStealth = true
    )
}
