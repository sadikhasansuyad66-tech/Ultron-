package com.ultronai.assistant

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.provider.Settings
import android.text.TextUtils
import android.view.accessibility.AccessibilityEvent

/**
 * User-enabled, transparent device navigation service.
 * It exposes only explicit Android global actions; it does not inspect or record screen content.
 */
class AccessibilityControlService : AccessibilityService() {
    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Intentionally no screen-content collection or background automation.
    }

    override fun onInterrupt() = Unit

    /** Performs a short, explicit user-requested tap at a normalized screen position. */
    fun tapScreen(xRatio: Float, yRatio: Float): Boolean {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.N) return false
        if (xRatio !in 0.05f..0.95f || yRatio !in 0.08f..0.92f) return false
        val metrics = resources.displayMetrics
        val x = metrics.widthPixels * xRatio
        val y = metrics.heightPixels * yRatio
        val path = android.graphics.Path().apply { moveTo(x, y) }
        val gesture = android.accessibilityservice.GestureDescription.Builder()
            .addStroke(android.accessibilityservice.GestureDescription.StrokeDescription(path, 0, 90))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    /** Directional swipe; only a single bounded gesture is dispatched per explicit command. */
    fun swipeScreen(direction: String): Boolean {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.N) return false
        val metrics = resources.displayMetrics
        val w = metrics.widthPixels.toFloat()
        val h = metrics.heightPixels.toFloat()
        val sx: Float
        val sy: Float
        val ex: Float
        val ey: Float
        when (direction) {
            "up" -> { sx = w * .5f; sy = h * .72f; ex = w * .5f; ey = h * .30f }
            "down" -> { sx = w * .5f; sy = h * .30f; ex = w * .5f; ey = h * .72f }
            "left" -> { sx = w * .82f; sy = h * .5f; ex = w * .18f; ey = h * .5f }
            "right" -> { sx = w * .18f; sy = h * .5f; ex = w * .82f; ey = h * .5f }
            else -> return false
        }
        val path = android.graphics.Path().apply { moveTo(sx, sy); lineTo(ex, ey) }
        val gesture = android.accessibilityservice.GestureDescription.Builder()
            .addStroke(android.accessibilityservice.GestureDescription.StrokeDescription(path, 0, 320))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    companion object {
        @Volatile var instance: AccessibilityControlService? = null
            private set

        fun isEnabled(context: Context): Boolean {
            val expected = context.packageName + "/" + AccessibilityControlService::class.java.name
            val enabled = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            val splitter = TextUtils.SimpleStringSplitter(':')
            splitter.setString(enabled)
            return splitter.any { it.equals(expected, ignoreCase = true) }
        }
    }
}
