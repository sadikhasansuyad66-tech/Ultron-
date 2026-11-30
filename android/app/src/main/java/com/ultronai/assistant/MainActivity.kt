package com.ultronai.assistant

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.os.BatteryManager
import android.os.PowerManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.content.IntentFilter
import android.provider.Settings
import android.provider.AlarmClock
import android.provider.MediaStore
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.PermissionRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import java.util.Locale

class MainActivity : ComponentActivity() {
    private lateinit var web: WebView
    private var pendingCommand: String? = null
    private var pendingWakeActivation: Boolean? = null
    private var pageLoaded = false
    private var nativeTts: TextToSpeech? = null
    @Volatile private var nativeTtsReady = false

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
        } else {
            notifyWeb("মাইক্রোফোন ব্যবহার করতে ULTRON AI-এর Microphone permission Allow করতে হবে।")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingCommand = intent.getStringExtra(WakeWordService.EXTRA_COMMAND)
        pendingWakeActivation = if (intent.hasExtra(WakeWordService.EXTRA_WAKE_ACTIVATED)) intent.getBooleanExtra(WakeWordService.EXTRA_WAKE_ACTIVATED, false) else null
        web = WebView(this)
        // Do not trigger touch haptics when the microphone UI is tapped.
        web.isHapticFeedbackEnabled = false
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.webViewClient = object : WebViewClient() {
            private fun isTrustedUltronUrl(uri: Uri): Boolean {
                return uri.scheme == "https" &&
                    uri.host == "sadikhasansuyad66-tech.github.io" &&
                    (uri.path == "/Ultron-" || uri.path?.startsWith("/Ultron-/") == true)
            }

            override fun shouldOverrideUrlLoading(view: WebView?, request: android.webkit.WebResourceRequest): Boolean {
                val uri = request.url
                if (isTrustedUltronUrl(uri)) return false

                // Never expose the JavaScript bridge to arbitrary websites inside this WebView.
                // Open ordinary external web links in the user's browser instead.
                if (uri.scheme == "https" || uri.scheme == "http") {
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, uri))
                    } catch (_: Exception) {
                        notifyWeb("লিংকটি খোলা যায়নি।")
                    }
                }
                return true
            }

            override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean {
                val uri = try { Uri.parse(url ?: "") } catch (_: Exception) { return true }
                if (isTrustedUltronUrl(uri)) return false
                if (uri.scheme == "https" || uri.scheme == "http") {
                    try { startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                    catch (_: Exception) { notifyWeb("লিংকটি খোলা যায়নি।") }
                }
                return true
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                val uri = try { Uri.parse(url ?: "") } catch (_: Exception) { return }
                if (!isTrustedUltronUrl(uri)) return
                pageLoaded = true
                deliverPendingCommand()
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest) {
                runOnUiThread {
                    val trustedOrigin = request.origin.host == "sadikhasansuyad66-tech.github.io"
                    val asksForAudio = request.resources.contains(PermissionRequest.RESOURCE_AUDIO_CAPTURE)
                    val hasMicPermission = ContextCompat.checkSelfPermission(
                        this@MainActivity, Manifest.permission.RECORD_AUDIO
                    ) == PackageManager.PERMISSION_GRANTED

                    if (trustedOrigin && asksForAudio && hasMicPermission) {
                        request.grant(arrayOf(PermissionRequest.RESOURCE_AUDIO_CAPTURE))
                    } else {
                        request.deny()
                        if (!hasMicPermission) {
                            notifyWeb("ULTRON AI-এর Microphone permission বন্ধ আছে। Android Settings থেকে Allow করুন।")
                        } else if (!trustedOrigin) {
                            notifyWeb("নিরাপত্তার কারণে অপরিচিত ওয়েবসাইটের Microphone অনুমতি দেওয়া হয়নি।")
                        } else {
                            notifyWeb("এই Microphone অনুরোধটি সমর্থিত নয়।")
                        }
                    }
                }
            }

            override fun onPermissionRequestCanceled(request: PermissionRequest) {
                request.deny()
            }
        }
        web.addJavascriptInterface(NativeBridge(), "UltronNative")
        setContentView(web)
        nativeTts = TextToSpeech(this) { result ->
            nativeTtsReady = result == TextToSpeech.SUCCESS
            if (nativeTtsReady) {
                nativeTts?.language = Locale("bn", "BD")
                nativeTts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) {
                        if (utteranceId == "ultron-native-tts") notifyNativeTtsDone()
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        if (utteranceId == "ultron-native-tts") notifyNativeTtsDone()
                    }
                    override fun onError(utteranceId: String?, errorCode: Int) {
                        if (utteranceId == "ultron-native-tts") notifyNativeTtsDone()
                    }
                })
            }
        }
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
        if (intent?.hasExtra(WakeWordService.EXTRA_WAKE_ACTIVATED) == true) {
            pendingWakeActivation = intent.getBooleanExtra(WakeWordService.EXTRA_WAKE_ACTIVATED, false)
        }
        if (intent?.hasExtra(WakeWordService.EXTRA_COMMAND) == true) {
            pendingCommand = intent.getStringExtra(WakeWordService.EXTRA_COMMAND)
        }
        deliverPendingCommand()
    }

    private fun deliverPendingCommand() {
        if (!::web.isInitialized || !pageLoaded) return
        val wake = pendingWakeActivation
        val command = pendingCommand
        if (wake == null && command == null) return
        val safe = org.json.JSONObject.quote(command ?: "")
        val wakeValue = wake ?: true
        val eventName = if (wake == false) "ultron-native-stop-live" else "ultron-native-wake"
        web.evaluateJavascript(
            "window.dispatchEvent(new CustomEvent('$eventName',{detail:{command:$safe}}));",
            null
        )
        pendingWakeActivation = null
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

    override fun onDestroy() {
        nativeTts?.stop()
        nativeTts?.shutdown()
        nativeTts = null
        nativeTtsReady = false
        super.onDestroy()
    }

    private fun notifyNativeTtsDone() {
        if (!::web.isInitialized || !pageLoaded) return
        runOnUiThread {
            if (::web.isInitialized && pageLoaded) {
                web.evaluateJavascript(
                    "window.dispatchEvent(new Event('ultron-native-tts-done'));",
                    null
                )
            }
        }
    }

    private fun speakNative(text: String): Boolean {
        if (!nativeTtsReady || text.isBlank()) return false
        val banglaLetters = text.count { it.code in 0x0980..0x09FF }
        val englishLetters = text.count { it.isLetter() && it.code !in 0x0980..0x09FF }
        val locale = if (banglaLetters > englishLetters) java.util.Locale("bn", "BD") else java.util.Locale.US
        val result = nativeTts?.setLanguage(locale) ?: TextToSpeech.LANG_MISSING_DATA
        if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) return false
        nativeTts?.setSpeechRate(0.92f)
        nativeTts?.speak(text.take(4000), TextToSpeech.QUEUE_FLUSH, null, "ultron-native-tts")
        return true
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

    private fun readDeviceStatus(): String {
        return try {
            val battery = getSystemService(Context.BATTERY_SERVICE) as BatteryManager
            val level = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            val batteryIntent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val chargeState = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            val charging = chargeState == BatteryManager.BATTERY_STATUS_CHARGING ||
                chargeState == BatteryManager.BATTERY_STATUS_FULL
            val temperatureTenths = batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) ?: -1
            val temperature = if (temperatureTenths >= 0) "${temperatureTenths / 10.0}°C" else "তথ্য নেই"
            val healthCode = batteryIntent?.getIntExtra(BatteryManager.EXTRA_HEALTH, -1) ?: -1
            val health = when (healthCode) {
                BatteryManager.BATTERY_HEALTH_GOOD -> "Good"
                BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Overheat"
                BatteryManager.BATTERY_HEALTH_DEAD -> "Dead"
                BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "Over voltage"
                BatteryManager.BATTERY_HEALTH_COLD -> "Cold"
                BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> "Failure"
                else -> "তথ্য নেই"
            }
            val pluggedCode = batteryIntent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
            val powerSource = when (pluggedCode) {
                BatteryManager.BATTERY_PLUGGED_AC -> "AC charger"
                BatteryManager.BATTERY_PLUGGED_USB -> "USB"
                BatteryManager.BATTERY_PLUGGED_WIRELESS -> "Wireless"
                else -> if (charging) "Connected" else "Unplugged"
            }
            val connectivity = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val network = connectivity.activeNetwork
            val caps = if (network != null) connectivity.getNetworkCapabilities(network) else null
            val connection = when {
                caps == null -> "Offline"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile data"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
                else -> "Connected"
            }
            val model = (Build.MANUFACTURER + " " + Build.MODEL).trim()
            "ফোন: $model\nAndroid: ${Build.VERSION.RELEASE}\nBattery: ${if (level >= 0) "$level%" else "তথ্য নেই"}\nCharging: ${if (charging) "হ্যাঁ" else "না"}\nPower source: $powerSource\nBattery temperature: $temperature\nBattery health: $health\nNetwork: $connection"
        } catch (e: Exception) {
            "Device status পাওয়া যায়নি: ${e.message ?: "অজানা সমস্যা"}"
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
        @JavascriptInterface fun stopLiveConversation() {
            runOnUiThread {
                startService(Intent(this@MainActivity, WakeWordService::class.java).apply {
                    action = WakeWordService.ACTION_STOP_LIVE
                })
            }
        }
        @JavascriptInterface fun setRecognitionLanguage(language: String): Boolean {
            if (language != "bn-BD" && language != "en-US") return false
            runOnUiThread {
                ContextCompat.startForegroundService(
                    this@MainActivity,
                    Intent(this@MainActivity, WakeWordService::class.java).putExtra(
                        WakeWordService.EXTRA_LANGUAGE, language
                    )
                )
            }
            return true
        }
        @JavascriptInterface fun isNativeApp(): Boolean = true
        @JavascriptInterface fun speakText(text: String): Boolean = speakNative(text)
        @JavascriptInterface fun stopSpeaking() { runOnUiThread { nativeTts?.stop() } }
        @JavascriptInterface fun requestBatteryOptimizationExemption(): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true
            val power = getSystemService(Context.POWER_SERVICE) as PowerManager
            if (power.isIgnoringBatteryOptimizations(packageName)) {
                notifyWeb("ULTRON-এর battery optimization exemption আগে থেকেই চালু আছে।")
                return true
            }
            runOnUiThread {
                try {
                    val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                        data = Uri.parse("package:" + packageName)
                    }
                    startActivity(intent)
                } catch (_: Exception) {
                    try { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
                    catch (_: Exception) { notifyWeb("Battery optimization settings খোলা যায়নি।") }
                }
            }
            return true
        }
        @JavascriptInterface fun getDeviceStatus(): String = readDeviceStatus()
        @JavascriptInterface fun readVisibleScreenText(): String {
            return AccessibilityControlService.instance?.readVisibleScreenText()
                ?: "স্ক্রিন পড়তে ULTRON-এর Accessibility permission চালু করুন।"
        }
        @JavascriptInterface fun clickVisibleText(label: String): Boolean =
            AccessibilityControlService.instance?.clickVisibleText(label) ?: false
        @JavascriptInterface fun typeIntoFocusedField(value: String): Boolean =
            AccessibilityControlService.instance?.typeIntoFocusedField(value) ?: false
        @JavascriptInterface fun launchApp(appName: String): Boolean {
            val key = appName.lowercase().trim()
            runOnUiThread {
                try {
                    val intent = when (key) {
                        "camera" -> Intent(MediaStore.ACTION_IMAGE_CAPTURE)
                        "phone" -> Intent(Intent.ACTION_DIAL)
                        "messages" -> Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:"))
                        "clock" -> Intent(AlarmClock.ACTION_SHOW_ALARMS)
                        "settings" -> Intent(Settings.ACTION_SETTINGS)
                        else -> {
                            val packages = when (key) {
                                "chrome" -> listOf("com.android.chrome", "com.chrome.beta")
                                "youtube" -> listOf("com.google.android.youtube")
                                "maps" -> listOf("com.google.android.apps.maps")
                                "whatsapp" -> listOf("com.whatsapp", "com.whatsapp.w4b")
                                "facebook" -> listOf("com.facebook.katana", "com.facebook.lite")
                                "instagram" -> listOf("com.instagram.android")
                                "gmail" -> listOf("com.google.android.gm")
                                "google" -> listOf("com.google.android.googlequicksearchbox")
                                "playstore" -> listOf("com.android.vending")
                                "contacts" -> listOf("com.google.android.contacts", "com.android.contacts")
                                "calendar" -> listOf("com.google.android.calendar")
                                "files" -> listOf("com.google.android.documentsui", "com.google.android.apps.nbu.files")
                                "calculator" -> listOf("com.google.android.calculator", "com.android.calculator2")
                                else -> emptyList()
                            }
                            packages.firstNotNullOfOrNull { packageName ->
                                packageManager.getLaunchIntentForPackage(packageName)
                            }
                        }
                    }
                    if (intent == null) {
                        notifyWeb("$key অ্যাপটি ফোনে পাওয়া যায়নি।")
                    } else {
                        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        startActivity(intent)
                    }
                } catch (_: Exception) {
                    notifyWeb("অ্যাপটি খোলা যায়নি।")
                }
            }
            return true
        }

        @JavascriptInterface fun openAlarm(): Boolean {
            runOnUiThread {
                try {
                    val intent = Intent(AlarmClock.ACTION_SHOW_ALARMS)
                    if (intent.resolveActivity(packageManager) != null) startActivity(intent)
                    else notifyWeb("এই ফোনে Alarm app পাওয়া যায়নি।")
                } catch (_: Exception) { notifyWeb("Alarm app খোলা যায়নি।") }
            }
            return true
        }

        @JavascriptInterface fun setAlarm(hour: Int, minute: Int, label: String): Boolean {
            if (hour !in 0..23 || minute !in 0..59) return false
            runOnUiThread {
                try {
                    val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                        putExtra(AlarmClock.EXTRA_HOUR, hour)
                        putExtra(AlarmClock.EXTRA_MINUTES, minute)
                        putExtra(AlarmClock.EXTRA_MESSAGE, label.take(60))
                        putExtra(AlarmClock.EXTRA_SKIP_UI, false)
                    }
                    if (intent.resolveActivity(packageManager) != null) startActivity(intent)
                    else notifyWeb("এই ফোনে Alarm app পাওয়া যায়নি।")
                } catch (_: Exception) {
                    notifyWeb("Alarm সেট করার স্ক্রিন খোলা যায়নি।")
                }
            }
            return true
        }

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

        @JavascriptInterface fun openAccessibilitySettings(): Boolean {
            runOnUiThread {
                try { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                catch (_: Exception) { notifyWeb("Accessibility Settings খোলা যায়নি।") }
            }
            return true
        }

        @JavascriptInterface fun isAccessibilityEnabled(): Boolean =
            AccessibilityControlService.isEnabled(this@MainActivity)

        @JavascriptInterface fun performDeviceAction(action: String): Boolean {
            val key = action.lowercase()
            val allowed = setOf("back", "home", "recents", "notifications", "quick_settings", "scroll_up", "scroll_down", "swipe_left", "swipe_right")
            if (!allowed.contains(key)) return false
            val service = AccessibilityControlService.instance ?: return false
            when (key) {
                "scroll_up" -> return service.swipeScreen("up")
                "scroll_down" -> return service.swipeScreen("down")
                "swipe_left" -> return service.swipeScreen("left")
                "swipe_right" -> return service.swipeScreen("right")
            }
            val globalAction = when (key) {
                "back" -> android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK
                "home" -> android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME
                "recents" -> android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_RECENTS
                "notifications" -> android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS
                "quick_settings" -> android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS
                else -> return false
            }
            return service.performGlobalAction(globalAction)
        }

        @JavascriptInterface fun tapScreen(xRatio: Float, yRatio: Float): Boolean {
            if (xRatio !in 0.05f..0.95f || yRatio !in 0.08f..0.92f) return false
            return AccessibilityControlService.instance?.tapScreen(xRatio, yRatio) ?: false
        }

        @JavascriptInterface fun openSystemSettings(section: String): Boolean {
            val action = when (section.lowercase()) {
                "wifi" -> Settings.ACTION_WIFI_SETTINGS
                "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
                "app" -> Settings.ACTION_APPLICATION_DETAILS_SETTINGS
                "location" -> Settings.ACTION_LOCATION_SOURCE_SETTINGS
                "display" -> Settings.ACTION_DISPLAY_SETTINGS
                "sound" -> Settings.ACTION_SOUND_SETTINGS
                "battery" -> Settings.ACTION_BATTERY_SAVER_SETTINGS
                "accessibility" -> Settings.ACTION_ACCESSIBILITY_SETTINGS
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