package com.ultronai.assistant

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.provider.Settings
import android.os.Build
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat

class MainActivity : ComponentActivity() {
    private lateinit var web: WebView
    private var pendingCommand: String? = null
    private var pageLoaded = false

    private var pendingTorchState: Boolean? = null
    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val desired = pendingTorchState
        pendingTorchState = null
        if (granted && desired != null) {
            val result = applyTorch(desired)
            notifyWeb(result.second)
        } else if (!granted) {
            notifyWeb("Flashlight চালাতে Camera permission প্রয়োজন।")
        }
    }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        if (result.isNotEmpty() && result.values.all { it }) {
            ContextCompat.startForegroundService(this, Intent(this, WakeWordService::class.java))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingCommand = intent.getStringExtra(WakeWordService.EXTRA_COMMAND)
        web = WebView(this)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                pageLoaded = true
                deliverPendingCommand()
            }
        }
        web.webChromeClient = WebChromeClient()
        web.addJavascriptInterface(NativeBridge(), "UltronNative")
        setContentView(web)
        web.loadUrl("https://sadikhasansuyad66-tech.github.io/Ultron-/")
        // Start the microphone foreground service automatically while the activity is visible.
        startWakeServiceIfAllowed()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        pendingCommand = intent?.getStringExtra(WakeWordService.EXTRA_COMMAND) ?: pendingCommand
        deliverPendingCommand()
    }

    private fun deliverPendingCommand() {
        val command = pendingCommand ?: return
        if (!::web.isInitialized || !pageLoaded) return
        val safe = org.json.JSONObject.quote(command)
        web.evaluateJavascript(
            "window.dispatchEvent(new CustomEvent('ultron-native-wake',{detail:{command:$safe}}));",
            null
        )
        pendingCommand = null
    }

    private fun startWakeServiceIfAllowed() {
        val permissions = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) permissions.add(Manifest.permission.POST_NOTIFICATIONS)
        val missing = permissions.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            permissionLauncher.launch(missing.toTypedArray())
            return
        }
        ContextCompat.startForegroundService(this, Intent(this, WakeWordService::class.java))
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (::web.isInitialized && web.canGoBack()) {
            web.goBack()
        } else {
            super.onBackPressed()
        }
    }

    private fun applyTorch(enabled: Boolean): Pair<String, String> {
        return try {
            val manager = getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val cameraId = manager.cameraIdList.firstOrNull { id ->
                manager.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return Pair("no_flash", "এই ফোনে Flashlight পাওয়া যায়নি।")
            manager.setTorchMode(cameraId, enabled)
            Pair(if (enabled) "on" else "off", if (enabled) "Flashlight চালু হয়েছে।" else "Flashlight বন্ধ হয়েছে।")
        } catch (e: SecurityException) {
            Pair("error", "Flashlight-এর জন্য Camera permission প্রয়োজন।")
        } catch (e: Exception) {
            Pair("error", "Flashlight চালু/বন্ধ করা যায়নি: " + (e.message ?: "অজানা সমস্যা"))
        }
    }

    private fun notifyWeb(message: String) {
        if (!::web.isInitialized || !pageLoaded) return
        val safe = org.json.JSONObject.quote(message)
        runOnUiThread {
            web.evaluateJavascript(
                "window.dispatchEvent(new CustomEvent('ultron-native-status',{detail:{message:$safe}}));",
                null
            )
        }
    }

    private fun stopWakeService() {
        stopService(Intent(this, WakeWordService::class.java))
    }

    inner class NativeBridge {
        @JavascriptInterface fun startWakeWord() {
            runOnUiThread { startWakeServiceIfAllowed() }
        }
        @JavascriptInterface fun stopWakeWord() {
            runOnUiThread { stopWakeService() }
        }
        @JavascriptInterface fun isNativeApp(): Boolean = true

        @JavascriptInterface fun setFlashlight(enabled: Boolean): String {
            if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                pendingTorchState = enabled
                runOnUiThread { cameraPermissionLauncher.launch(Manifest.permission.CAMERA) }
                return "permission_requested"
            }
            return applyTorch(enabled).first
        }

        @JavascriptInterface fun adjustVolume(direction: String): Boolean {
            val adjustment = when (direction.lowercase()) {
                "up" -> AudioManager.ADJUST_RAISE
                "down" -> AudioManager.ADJUST_LOWER
                else -> return false
            }
            val audio = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, adjustment, AudioManager.FLAG_SHOW_UI)
            return true
        }

        @JavascriptInterface fun openSystemSettings(section: String): Boolean {
            val action = when (section.lowercase()) {
                "wifi" -> Settings.ACTION_WIFI_SETTINGS
                "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
                "app" -> Settings.ACTION_APPLICATION_DETAILS_SETTINGS
                else -> return false
            }
            runOnUiThread {
                try {
                    startActivity(Intent(action).apply {
                        if (section.lowercase() == "app") data = android.net.Uri.parse("package:" + packageName)
                    })
                } catch (_: Exception) {
                    notifyWeb("এই System Settings খোলা যায়নি।")
                }
            }
            return true
        }
    }
}