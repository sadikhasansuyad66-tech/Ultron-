package com.mayaai.assistant

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import java.util.Locale

class MainActivity : Activity(), TextToSpeech.OnInitListener {
    private lateinit var web: WebView
    private var speech: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this, this)
        web = WebView(this)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.allowFileAccess = true
        web.webChromeClient = WebChromeClient()
        web.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (intent?.getBooleanExtra("maya_wake_word_triggered", false) == true) {
                    web.evaluateJavascript("window.mayaWakeWordTriggered && window.mayaWakeWordTriggered()", null)
                    intent.removeExtra("maya_wake_word_triggered")
                }
            }
        }
        web.addJavascriptInterface(MayaBridge(), "MayaNative")
        setContentView(web)
        web.loadUrl("file:///android_asset/index.html")
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 71)
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 72)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (::web.isInitialized && intent?.getBooleanExtra("maya_wake_word_triggered", false) == true) {
            web.post { web.evaluateJavascript("window.mayaWakeWordTriggered && window.mayaWakeWordTriggered()", null) }
        }
    }

    override fun onInit(status: Int) {
        ttsReady = status == TextToSpeech.SUCCESS
        if (ttsReady) {
            tts?.language = Locale("bn", "BD")
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) { sendToPage("mayaVoiceState", "speaking") }
                override fun onDone(utteranceId: String?) { sendToPage("mayaVoiceState", "idle") }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) { sendToPage("mayaVoiceState", "idle") }
            })
        }
    }

    private fun sendToPage(method: String, value: String) {
        val safe = org.json.JSONObject.quote(value)
        runOnUiThread { if (::web.isInitialized) web.evaluateJavascript("window.$method && window.$method($safe)", null) }
    }

    private inner class MayaBridge {
        @JavascriptInterface fun startWakeWord() {
            runOnUiThread {
                if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 71)
                    sendToPage("mayaWakeWordState", "মাইক্রোফোন অনুমতি দিন, তারপর আবার চালু করুন।")
                    return@runOnUiThread
                }
                if (!SpeechRecognizer.isRecognitionAvailable(this@MainActivity)) {
                    sendToPage("mayaWakeWordState", "এই ফোনে Speech Recognition পাওয়া যায়নি।")
                    return@runOnUiThread
                }
                try {
                    val service = Intent(this@MainActivity, WakeWordService::class.java)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(service) else startService(service)
                    sendToPage("mayaWakeWordState", "Hey Maya standby চালু হয়েছে।")
                } catch (e: Exception) { sendToPage("mayaWakeWordState", "Wake Word চালু হয়নি: " + (e.message ?: "অজানা সমস্যা")) }
            }
        }
        @JavascriptInterface fun stopWakeWord() {
            runOnUiThread {
                stopService(Intent(this@MainActivity, WakeWordService::class.java))
                sendToPage("mayaWakeWordState", "Wake Word বন্ধ করা হয়েছে।")
            }
        }
        @JavascriptInterface fun startListening(language: String) {
            runOnUiThread {
                if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 71); return@runOnUiThread
                }
                if (!SpeechRecognizer.isRecognitionAvailable(this@MainActivity)) {
                    sendToPage("mayaVoiceError", "এই ফোনে Speech Recognition service পাওয়া যায়নি। Google app বা speech service আপডেট করুন।"); return@runOnUiThread
                }
                tts?.stop()
                sendToPage("mayaVoiceState", "idle")
                speech?.cancel()
                speech?.destroy()
                speech = SpeechRecognizer.createSpeechRecognizer(this@MainActivity)
                speech?.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) { sendToPage("mayaVoiceState", "listening") }
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() { sendToPage("mayaVoiceState", "processing") }
                    override fun onError(error: Int) { sendToPage("mayaVoiceState", "idle"); sendToPage("mayaVoiceError", "ভয়েস শোনা যায়নি। আবার চেষ্টা করো। (কোড $error)") }
                    override fun onResults(results: Bundle?) {
                        val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                        sendToPage("mayaVoiceState", "idle")
                        if (text.isNotBlank()) sendToPage("mayaVoiceResult", text)
                    }
                    override fun onPartialResults(partialResults: Bundle?) {
                        val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                        if (partial.isNotBlank()) sendToPage("mayaVoicePartial", partial)
                    }
                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })
                val localeTag = when (language) { "en" -> "en-US"; "hi" -> "hi-IN"; else -> "bn-BD" }
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, localeTag)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, localeTag)
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                }
                speech?.startListening(intent)
            }
        }
        @JavascriptInterface fun stopListening() { runOnUiThread { speech?.stopListening() } }
        @JavascriptInterface fun speak(text: String, language: String) {
            runOnUiThread {
                if (ttsReady) {
                    speech?.cancel()
                    speech?.destroy()
                    speech = null
                    tts?.language = when (language) { "en" -> Locale.US; "hi" -> Locale("hi", "IN"); else -> Locale("bn", "BD") }
                    tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "maya_reply")
                } else Toast.makeText(this@MainActivity, "Text-to-Speech প্রস্তুত নয়", Toast.LENGTH_SHORT).show()
            }
        }
        @JavascriptInterface fun stopSpeaking() { runOnUiThread { tts?.stop(); sendToPage("mayaVoiceState", "idle") } }
        @JavascriptInterface fun deviceInfo(): String = "Android"
    }

    override fun onDestroy() {
        speech?.destroy()
        tts?.stop()
        tts?.shutdown()
        web.destroy()
        super.onDestroy()
    }
}
