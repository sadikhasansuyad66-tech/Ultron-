package com.ultronai.assistant

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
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
    }
}