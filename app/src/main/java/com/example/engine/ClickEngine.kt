package com.example.engine

import android.os.SystemClock
import com.example.data.model.ClickMode
import com.example.data.model.ClickPreset
import com.example.data.model.ClickPulse
import com.example.data.model.PresetBounds
import com.example.data.model.StopMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

data class ClickEngineState(
    val isRunning: Boolean = false,
    val totalClicks: Long = 0L,
    val actualCps: Double = 0.0,
    val elapsedMs: Long = 0L,
    val remainingTimerSec: Long? = null,
    val targetStopCount: Long? = null,
    val activePointIndex: Int = 0,
    val lastOffsetDxPx: Float = 0f,
    val lastOffsetDyPx: Float = 0f,
    val lastIntervalMs: Long = 0L,
    val recentPulses: List<ClickPulse> = emptyList(),
    val stopReason: String? = null
)

/**
 * High-precision, drift-compensated Coroutine auto-click engine running inside the app sandbox.
 * Supports single-point & multi-point sequence cycling, anti-detection random spatial offset
 * and interval jitter, and countdown timer / target count auto-stop.
 */
class ClickEngine(private val scope: CoroutineScope) {
    private val _state = MutableStateFlow(ClickEngineState())
    val state: StateFlow<ClickEngineState> = _state.asStateFlow()

    private var runJob: Job? = null
    private var pulseIdCounter = 0L

    fun start(
        preset: ClickPreset,
        onClickFired: (ClickPulse) -> Unit = {},
        onAutoStopped: (String) -> Unit = {}
    ): String? {
        PresetBounds.validate(preset)?.let { return it }
        if (preset.points.isEmpty()) return "请至少在画布上保留一个点击目标点位。"

        stop(reason = null)

        val effectivePoints = if (preset.clickModeEnum == ClickMode.SINGLE) {
            listOf(preset.points.first())
        } else {
            preset.points
        }

        val stopMode = preset.stopModeEnum
        val durationLimitMs = if (stopMode == StopMode.TIMER) preset.stopDurationSec * 1000L else null
        val countLimit = if (stopMode == StopMode.COUNT) preset.stopCount else null

        _state.value = ClickEngineState(
            isRunning = true,
            totalClicks = 0L,
            actualCps = 0.0,
            elapsedMs = 0L,
            remainingTimerSec = if (stopMode == StopMode.TIMER) preset.stopDurationSec else null,
            targetStopCount = countLimit,
            activePointIndex = 0,
            recentPulses = emptyList(),
            stopReason = null
        )

        runJob = scope.launch(Dispatchers.Default) {
            val startRealtimeMs = SystemClock.elapsedRealtime()
            val recentTimestamps = ArrayDeque<Long>()
            var clickCount = 0L
            var pointCursor = 0
            var nextScheduledMs = startRealtimeMs

            while (isActive) {
                val now = SystemClock.elapsedRealtime()
                val elapsed = now - startRealtimeMs

                if (durationLimitMs != null && elapsed >= durationLimitMs) {
                    val reason = "定时 ${preset.stopDurationSec} 秒已到，自动停止连点（共点击 $clickCount 次）"
                    _state.update {
                        it.copy(
                            isRunning = false,
                            elapsedMs = durationLimitMs,
                            remainingTimerSec = 0L,
                            stopReason = reason
                        )
                    }
                    onAutoStopped(reason)
                    break
                }

                if (countLimit != null && clickCount >= countLimit) {
                    val reason = "已达到设定次数 $countLimit 次，自动停止连点"
                    _state.update {
                        it.copy(
                            isRunning = false,
                            elapsedMs = elapsed,
                            stopReason = reason
                        )
                    }
                    onAutoStopped(reason)
                    break
                }

                val targetPoint = effectivePoints[pointCursor % effectivePoints.size]
                val (dxPx, dyPx) = if (preset.antiDetectEnabled && preset.randomOffsetPx > 0L) {
                    // Uniform disk sampling for natural circular scatter
                    val angle = Random.nextDouble(0.0, 2.0 * PI)
                    val radius = sqrt(Random.nextDouble()) * preset.randomOffsetPx.toDouble()
                    Pair((cos(angle) * radius).toFloat(), (sin(angle) * radius).toFloat())
                } else {
                    Pair(0f, 0f)
                }

                val baseDelay = (preset.intervalMs + targetPoint.delayMs)
                    .coerceIn(PresetBounds.MIN_INTERVAL_MS, PresetBounds.MAX_INTERVAL_MS)
                val jitter = if (preset.antiDetectEnabled && preset.randomIntervalJitterMs > 0L) {
                    Random.nextLong(-preset.randomIntervalJitterMs, preset.randomIntervalJitterMs + 1L)
                } else {
                    0L
                }
                val actualInterval = (baseDelay + jitter)
                    .coerceAtLeast(PresetBounds.MIN_INTERVAL_MS)

                clickCount += 1L
                pulseIdCounter += 1L

                // Sliding 1-second window for real-time CPS readout
                recentTimestamps.addLast(now)
                while (recentTimestamps.isNotEmpty() && now - recentTimestamps.first() > 1000L) {
                    recentTimestamps.removeFirst()
                }
                val cps = if (elapsed < 1000L) {
                    if (elapsed > 0L) (clickCount * 1000.0 / elapsed).coerceAtMost(preset.targetCps * 1.5)
                    else preset.targetCps
                } else {
                    recentTimestamps.size.toDouble()
                }

                val pulse = ClickPulse(
                    id = pulseIdCounter,
                    xRatio = targetPoint.xRatio.toFloat(),
                    yRatio = targetPoint.yRatio.toFloat(),
                    pointIndex = pointCursor % effectivePoints.size,
                    offsetDxPx = dxPx,
                    offsetDyPx = dyPx,
                    actualIntervalMs = actualInterval,
                    timestampMs = System.currentTimeMillis()
                )

                val remainingSec = durationLimitMs?.let {
                    ((it - elapsed).coerceAtLeast(0L) / 1000.0).roundToLong()
                }

                _state.update { current ->
                    current.copy(
                        isRunning = true,
                        totalClicks = clickCount,
                        actualCps = cps,
                        elapsedMs = elapsed,
                        remainingTimerSec = remainingSec,
                        activePointIndex = pointCursor % effectivePoints.size,
                        lastOffsetDxPx = dxPx,
                        lastOffsetDyPx = dyPx,
                        lastIntervalMs = actualInterval,
                        recentPulses = (current.recentPulses + pulse).takeLast(14)
                    )
                }

                onClickFired(pulse)
                pointCursor += 1

                if (countLimit != null && clickCount >= countLimit) {
                    val reason = "已达到设定次数 $countLimit 次，自动停止连点"
                    _state.update {
                        it.copy(
                            isRunning = false,
                            elapsedMs = SystemClock.elapsedRealtime() - startRealtimeMs,
                            stopReason = reason
                        )
                    }
                    onAutoStopped(reason)
                    break
                }

                nextScheduledMs += actualInterval
                val sleepMs = (nextScheduledMs - SystemClock.elapsedRealtime()).coerceAtLeast(1L)
                // If system was paused or lagged, reset anchor to prevent burst flood
                if (SystemClock.elapsedRealtime() - nextScheduledMs > actualInterval * 3) {
                    nextScheduledMs = SystemClock.elapsedRealtime()
                }
                delay(sleepMs)
            }
        }
        return null
    }

    fun stop(reason: String? = "已手动停止连点") {
        runJob?.cancel()
        runJob = null
        _state.update { current ->
            if (current.isRunning || reason != null) {
                current.copy(isRunning = false, stopReason = reason ?: current.stopReason)
            } else {
                current
            }
        }
    }

    fun clearPulses() {
        _state.update { it.copy(recentPulses = emptyList(), totalClicks = 0L, elapsedMs = 0L, stopReason = null) }
    }
}
