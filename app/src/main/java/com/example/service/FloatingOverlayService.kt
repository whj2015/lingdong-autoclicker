package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.data.model.ClickMode
import com.example.data.model.ClickPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * System-wide desktop floating overlay service using WindowManager (TYPE_APPLICATION_OVERLAY).
 * Renders:
 *  1) Draggable floating control bar (Play/Stop, +Point, -Point, Switch Preset, Stealth Hide, Close)
 *  2) Ultra-compact Stealth Restore Pill when hidden during recording/gaming
 *  3) Numbered draggable Target Crosshair Markers (which automatically become FLAG_NOT_TOUCHABLE
 *     while clicking is active so dispatched gestures hit the underlying app cleanly)
 */
class FloatingOverlayService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var windowManager: WindowManager

    private var controlView: LinearLayout? = null
    private var controlParams: WindowManager.LayoutParams? = null
    private var playBtnView: TextView? = null
    private var countBadgeView: TextView? = null

    private var stealthPillView: TextView? = null
    private var stealthPillParams: WindowManager.LayoutParams? = null

    private val targetMarkerViews = mutableListOf<Pair<TextView, WindowManager.LayoutParams>>()
    private var observerJob: Job? = null
    private var activeDragIndex: Int = -1

    private var screenW = 1080
    private var screenH = 2400

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        refreshScreenBounds()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                SystemClickBridge.stopClicking()
                removeAllOverlayViews()
                SystemClickBridge.setOverlayRunning(false)
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                startAsForeground()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !android.provider.Settings.canDrawOverlays(this)) {
                    Toast.makeText(this, "请先授予悬浮窗权限", Toast.LENGTH_SHORT).show()
                    SystemClickBridge.setOverlayRunning(false)
                    stopSelf()
                    return START_NOT_STICKY
                }
                ensureControlPanelCreated()
                ensureStealthPillCreated()
                startObservingBridge()
                SystemClickBridge.setOverlayRunning(true)
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        observerJob?.cancel()
        removeAllOverlayViews()
        SystemClickBridge.setOverlayRunning(false)
        serviceScope.cancel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startAsForeground() {
        val channelId = "lingdong_overlay_channel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                channelId,
                getString(R.string.overlay_channel_name),
                NotificationManager.IMPORTANCE_LOW
            )
            nm.createNotificationChannel(channel)
        }

        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, FloatingOverlayService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification: Notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(getString(R.string.overlay_notification_title))
            .setContentText(getString(R.string.overlay_notification_body))
            .setContentIntent(pendingIntent)
            .addAction(0, "关闭悬浮窗", stopPendingIntent)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun overlayWindowType(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
    }

    private fun refreshScreenBounds() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.currentWindowMetrics.bounds
            screenW = bounds.width().coerceAtLeast(320)
            screenH = bounds.height().coerceAtLeast(480)
        } else {
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getRealMetrics(metrics)
            screenW = metrics.widthPixels.coerceAtLeast(320)
            screenH = metrics.heightPixels.coerceAtLeast(480)
        }
        SystemClickBridge.updateScreenSize(screenW, screenH)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

    private fun ensureControlPanelCreated() {
        if (controlView != null) return

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            minimumWidth = dp(68)
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#E6111726"))
                cornerRadius = dp(22).toFloat()
                setStroke(dp(1), Color.parseColor("#00E5FF"))
            }
        }

        var lastHintTapMs = 0L
        val dragHint = TextView(this).apply {
            text = "≡ 灵动"
            textSize = 11f
            isSingleLine = true
            maxLines = 1
            ellipsize = null
            setTextColor(Color.parseColor("#A2B2C9"))
            gravity = Gravity.CENTER
            contentDescription = "拖动悬浮窗，双击灵动切换回应用"
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            setPadding(dp(4), dp(6), dp(4), dp(6))
            setOnClickListener {
                val now = android.os.SystemClock.uptimeMillis()
                if (now - lastHintTapMs <= 400L) {
                    lastHintTapMs = 0L
                    openAppFromOverlay()
                } else {
                    lastHintTapMs = now
                }
            }
        }
        container.addView(dragHint)

        val playBtn = createOverlayButton("▶", "#00E5FF", "#001F26") {
            if (!AutoClickAccessibilityService.isRunning()) {
                Toast.makeText(
                    this,
                    "请先在「连点工坊」开启无障碍点击服务权限",
                    Toast.LENGTH_LONG
                ).show()
                SystemClickBridge.openAccessibilitySettings(this)
            } else {
                SystemClickBridge.toggleClicking(this)
            }
        }
        playBtnView = playBtn
        container.addView(playBtn)

        val counterBadge = TextView(this).apply {
            text = "0"
            textSize = 11f
            setTextColor(Color.parseColor("#1DE9B6"))
            gravity = Gravity.CENTER
            setPadding(dp(2), dp(4), dp(2), dp(4))
        }
        countBadgeView = counterBadge
        container.addView(counterBadge)

        container.addView(createOverlayButton("+", "#1A2336", "#F0F5FA") {
            SystemClickBridge.addTargetPoint()
        })
        container.addView(createOverlayButton("−", "#1A2336", "#F0F5FA") {
            SystemClickBridge.removeLastTargetPoint()
        })
        container.addView(createOverlayButton("⇄", "#1A2336", "#FFB74D") {
            SystemClickBridge.cycleNextPreset()
            Toast.makeText(this, "方案: ${SystemClickBridge.activeConfig.value.name}", Toast.LENGTH_SHORT).show()
        })
        container.addView(createOverlayButton("隐身", "#232F47", "#A2B2C9", textSizeSp = 10f) {
            SystemClickBridge.setStealthHidden(true)
            Toast.makeText(this, "已隐藏面板 · 点击右上角恢复标签呼出", Toast.LENGTH_SHORT).show()
        })
        container.addView(createOverlayButton("×", "#4F0E16", "#FFDAD9") {
            startService(Intent(this, FloatingOverlayService::class.java).apply {
                action = ACTION_STOP
            })
        })

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(12)
            y = (screenH * 0.25f).roundToInt()
        }

        attachDragListener(
            view = dragHint,
            params = params,
            boundsView = container,
            onDragStateChanged = {},
            onMoved = {
                windowManager.updateViewLayout(container, params)
            }
        )

        windowManager.addView(container, params)
        controlView = container
        controlParams = params
    }

    private fun ensureStealthPillCreated() {
        if (stealthPillView != null) return

        val pill = TextView(this).apply {
            text = "恢复面板"
            textSize = 11f
            setTextColor(Color.parseColor("#00E5FF"))
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#73111726"))
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), Color.parseColor("#8000E5FF"))
            }
            visibility = View.GONE
            setOnClickListener {
                SystemClickBridge.setStealthHidden(false)
            }
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = dp(10)
            y = dp(48)
        }

        windowManager.addView(pill, params)
        stealthPillView = pill
        stealthPillParams = params
    }

    private fun createOverlayButton(
        label: String,
        bgHex: String,
        fgHex: String,
        textSizeSp: Float = 15f,
        onClick: () -> Unit
    ): TextView {
        return TextView(this).apply {
            text = label
            textSize = textSizeSp
            setTextColor(Color.parseColor(fgHex))
            gravity = Gravity.CENTER
            val sizePx = dp(40)
            layoutParams = LinearLayout.LayoutParams(sizePx, sizePx).apply {
                topMargin = dp(4)
                bottomMargin = dp(2)
            }
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor(bgHex))
            }
            setOnClickListener { onClick() }
        }
    }

    private fun startObservingBridge() {
        observerJob?.cancel()
        observerJob = serviceScope.launch {
            launch {
                SystemClickBridge.activeConfig.collectLatest { preset ->
                    val points = if (preset.clickModeEnum == ClickMode.SINGLE) {
                        preset.points.take(1)
                    } else {
                        preset.points
                    }
                    syncTargetMarkers(
                        points = points,
                        isRunning = SystemClickBridge.engineState.value.isRunning,
                        stealthHidden = SystemClickBridge.isStealthHidden.value,
                        hideTargets = SystemClickBridge.hideTargetsInStealth.value
                    )
                }
            }
            launch {
                SystemClickBridge.engineState.collectLatest { engine ->
                    playBtnView?.apply {
                        text = if (engine.isRunning) "■" else "▶"
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.OVAL
                            setColor(Color.parseColor(if (engine.isRunning) "#FF5E6C" else "#00E5FF"))
                        }
                    }
                    countBadgeView?.text = engine.totalClicks.toString()
                    updateTargetMarkersTouchability(
                        isRunning = engine.isRunning,
                        stealthHidden = SystemClickBridge.isStealthHidden.value,
                        hideTargets = SystemClickBridge.hideTargetsInStealth.value
                    )
                }
            }
            launch {
                SystemClickBridge.isStealthHidden.collectLatest { hidden ->
                    controlView?.visibility = if (hidden) View.GONE else View.VISIBLE
                    stealthPillView?.visibility = if (hidden) View.VISIBLE else View.GONE
                    updateTargetMarkersTouchability(
                        isRunning = SystemClickBridge.engineState.value.isRunning,
                        stealthHidden = hidden,
                        hideTargets = SystemClickBridge.hideTargetsInStealth.value
                    )
                }
            }
            launch {
                SystemClickBridge.panelOpacity.collectLatest { opacity ->
                    controlView?.alpha = opacity
                }
            }
            launch {
                SystemClickBridge.hideTargetsInStealth.collectLatest { hide ->
                    updateTargetMarkersTouchability(
                        isRunning = SystemClickBridge.engineState.value.isRunning,
                        stealthHidden = SystemClickBridge.isStealthHidden.value,
                        hideTargets = hide
                    )
                }
            }
        }
    }

    private fun syncTargetMarkers(
        points: List<ClickPoint>,
        isRunning: Boolean,
        stealthHidden: Boolean,
        hideTargets: Boolean
    ) {
        refreshScreenBounds()
        // Rebuild target views cleanly when point count changes
        if (targetMarkerViews.size != points.size) {
            targetMarkerViews.forEach { (view, _) ->
                runCatching { windowManager.removeView(view) }
            }
            targetMarkerViews.clear()

            val markerSize = dp(46)
            points.forEachIndexed { index, pt ->
                val marker = TextView(this).apply {
                    text = "${index + 1}"
                    textSize = 14f
                    setTextColor(Color.WHITE)
                    gravity = Gravity.CENTER
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(Color.parseColor("#6600E5FF"))
                        setStroke(dp(2), Color.parseColor("#00E5FF"))
                    }
                }

                val flags = computeMarkerFlags(isRunning)
                val params = WindowManager.LayoutParams(
                    markerSize,
                    markerSize,
                    overlayWindowType(),
                    flags,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    gravity = Gravity.TOP or Gravity.START
                    x = (pt.xRatio * screenW - markerSize / 2f).roundToInt().coerceIn(0, (screenW - markerSize).coerceAtLeast(0))
                    y = (pt.yRatio * screenH - markerSize / 2f).roundToInt().coerceIn(0, (screenH - markerSize).coerceAtLeast(0))
                }

                attachDragListener(
                    view = marker,
                    params = params,
                    onDragStateChanged = { dragging ->
                        activeDragIndex = if (dragging) index else -1
                    },
                    onMoved = {
                        windowManager.updateViewLayout(marker, params)
                        val centerXRatio = ((params.x + markerSize / 2f) / screenW.toFloat()).toDouble()
                        val centerYRatio = ((params.y + markerSize / 2f) / screenH.toFloat()).toDouble()
                        SystemClickBridge.moveTargetPoint(index, centerXRatio, centerYRatio)
                    }
                )

                marker.visibility = if (stealthHidden && hideTargets) View.GONE else View.VISIBLE
                windowManager.addView(marker, params)
                targetMarkerViews.add(marker to params)
            }
        } else {
            val markerSize = dp(46)
            targetMarkerViews.forEachIndexed { index, (marker, params) ->
                if (activeDragIndex == index) return@forEachIndexed
                val pt = points[index]
                params.x = (pt.xRatio * screenW - markerSize / 2f).roundToInt().coerceIn(0, (screenW - markerSize).coerceAtLeast(0))
                params.y = (pt.yRatio * screenH - markerSize / 2f).roundToInt().coerceIn(0, (screenH - markerSize).coerceAtLeast(0))
                params.flags = computeMarkerFlags(isRunning)
                marker.visibility = if (stealthHidden && hideTargets) View.GONE else View.VISIBLE
                runCatching { windowManager.updateViewLayout(marker, params) }
            }
        }
    }

    private fun updateTargetMarkersTouchability(
        isRunning: Boolean,
        stealthHidden: Boolean,
        hideTargets: Boolean
    ) {
        val flags = computeMarkerFlags(isRunning)
        targetMarkerViews.forEach { (marker, params) ->
            params.flags = flags
            marker.visibility = if (stealthHidden && hideTargets) View.GONE else View.VISIBLE
            marker.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor(if (isRunning) "#551DE9B6" else "#6600E5FF"))
                setStroke(dp(2), Color.parseColor(if (isRunning) "#1DE9B6" else "#00E5FF"))
            }
            runCatching { windowManager.updateViewLayout(marker, params) }
        }
    }

    private fun computeMarkerFlags(isRunning: Boolean): Int {
        val base = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        // Crucial: while auto-clicking is active, make target markers non-touchable so dispatched taps pass straight through to the underlying app!
        return if (isRunning) base or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE else base
    }

    private fun openAppFromOverlay() {
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
        }
        runCatching { startActivity(launchIntent) }
            .onFailure {
                Toast.makeText(this, "无法直接拉起应用，请从桌面或通知栏打开", Toast.LENGTH_SHORT).show()
            }
    }

    private fun attachDragListener(
        view: View,
        params: WindowManager.LayoutParams,
        boundsView: View = view,
        onDragStateChanged: (Boolean) -> Unit,
        onMoved: () -> Unit
    ) {
        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var moved = false
        val dragSlopPx = dp(8)

        view.setOnTouchListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    moved = false
                    onDragStateChanged(true)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - initialTouchX).roundToInt()
                    val dy = (event.rawY - initialTouchY).roundToInt()
                    if (abs(dx) > dragSlopPx || abs(dy) > dragSlopPx) {
                        moved = true
                    }
                    if (moved) {
                        val boundW = boundsView.width.takeIf { it > 0 } ?: dp(68)
                        val boundH = boundsView.height.takeIf { it > 0 } ?: dp(46)
                        params.x = (initialX + dx).coerceIn(0, (screenW - boundW).coerceAtLeast(0))
                        params.y = (initialY + dy).coerceIn(0, (screenH - boundH).coerceAtLeast(0))
                        onMoved()
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    onDragStateChanged(false)
                    if (!moved) {
                        v.performClick()
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    onDragStateChanged(false)
                    true
                }
                else -> false
            }
        }
    }

    private fun removeAllOverlayViews() {
        controlView?.let { runCatching { windowManager.removeView(it) } }
        controlView = null
        controlParams = null
        playBtnView = null
        countBadgeView = null

        stealthPillView?.let { runCatching { windowManager.removeView(it) } }
        stealthPillView = null
        stealthPillParams = null

        targetMarkerViews.forEach { (view, _) ->
            runCatching { windowManager.removeView(view) }
        }
        targetMarkerViews.clear()
    }

    companion object {
        const val ACTION_START = "com.example.service.ACTION_START_OVERLAY"
        const val ACTION_STOP = "com.example.service.ACTION_STOP_OVERLAY"
        private const val NOTIFICATION_ID = 7001
    }
}
