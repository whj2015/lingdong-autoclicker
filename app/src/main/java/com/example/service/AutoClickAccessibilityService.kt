package com.example.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Path
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import com.example.data.model.PresetBounds

class AutoClickAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        syncDisplayMetrics()
        SystemClickBridge.setAccessibilityConnected(true)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Intentionally lightweight: we do not read or scrape UI hierarchy from other apps.
    }

    override fun onInterrupt() {
        SystemClickBridge.stopClicking()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (instance === this) {
            instance = null
        }
        SystemClickBridge.stopClicking()
        SystemClickBridge.setAccessibilityConnected(false)
    }

    fun dispatchTap(xPx: Float, yPx: Float, durationMs: Long = 35L) {
        val safeDuration = durationMs.coerceIn(PresetBounds.MIN_PRESS_MS, 1000L)
        val path = Path().apply {
            moveTo(xPx.coerceAtLeast(1f), yPx.coerceAtLeast(1f))
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, safeDuration)
        val gesture = GestureDescription.Builder()
            .addStroke(stroke)
            .build()
        dispatchGesture(gesture, null, null)
    }

    private fun syncDisplayMetrics() {
        val wm = getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            val bounds = wm.currentWindowMetrics.bounds
            SystemClickBridge.updateScreenSize(bounds.width(), bounds.height())
        } else {
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(metrics)
            SystemClickBridge.updateScreenSize(metrics.widthPixels, metrics.heightPixels)
        }
    }

    companion object {
        @Volatile
        var instance: AutoClickAccessibilityService? = null
            private set

        fun isRunning(): Boolean = instance != null

        fun isEnabledInSettings(context: Context): Boolean {
            return try {
                val enabled = Settings.Secure.getString(
                    context.contentResolver,
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
                ) ?: return false
                enabled.contains(context.packageName, ignoreCase = true) &&
                    enabled.contains(AutoClickAccessibilityService::class.java.simpleName, ignoreCase = true)
            } catch (_: Exception) {
                false
            }
        }
    }
}
