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

    /** Executes a single, user-triggered vertical swipe; no screen text or content is read. */
    fun scrollScreen(direction: String): Boolean {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.N) return false
        val metrics = resources.displayMetrics
        val x = metrics.widthPixels * 0.5f
        val startY: Float
        val endY: Float
        when (direction) {
            "up" -> { startY = metrics.heightPixels * 0.72f; endY = metrics.heightPixels * 0.32f }
            "down" -> { startY = metrics.heightPixels * 0.32f; endY = metrics.heightPixels * 0.72f }
            else -> return false
        }
        val path = android.graphics.Path().apply {
            moveTo(x, startY)
            lineTo(x, endY)
        }
        val gesture = android.accessibilityservice.GestureDescription.Builder()
            .addStroke(android.accessibilityservice.GestureDescription.StrokeDescription(path, 0, 350))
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
