package com.ultronai.assistant

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import java.util.Locale

class WakeWordService : Service(), RecognitionListener {
    private var recognizer: SpeechRecognizer? = null
    private var beepMuteRestore: Runnable? = null
    private val beepHandler = Handler(Looper.getMainLooper())
    private val handler = Handler(Looper.getMainLooper())
    private val commandTimeoutHandler = Handler(Looper.getMainLooper())
    private var wakeLock: PowerManager.WakeLock? = null
    private var listening = false
    private var awaitingCommand = false
    private var liveConversationActive = false
    private var restarting = false
    private var activeLocale = "en-US"
    private var wakeHandled = false
    private var low20AlertSent = false
    private var low10AlertSent = false
    private var fullAlertSent = false
    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != Intent.ACTION_BATTERY_CHANGED) return
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
            val percent = if (level >= 0) (level * 100 / scale) else -1
            val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
            if (percent < 0) return
            if (percent > 20) low20AlertSent = false
            if (percent > 10) low10AlertSent = false
            if (!plugged) fullAlertSent = false
            when {
                percent <= 10 && !plugged && !low10AlertSent -> {
                    low10AlertSent = true
                    sendBatteryAlert("ব্যাটারি খুব কম: $percent%", "ফোন চার্জে দিন। ব্যাটারি ১০% বা তার নিচে।")
                }
                percent <= 20 && !plugged && !low20AlertSent -> {
                    low20AlertSent = true
                    sendBatteryAlert("ব্যাটারি কম: $percent%", "ব্যাটারি ২০% বা তার নিচে। শিগগির চার্জ দিন।")
                }
                percent >= 100 && plugged && !fullAlertSent -> {
                    fullAlertSent = true
                    sendBatteryAlert("চার্জ সম্পূর্ণ", "ফোনের ব্যাটারি ১০০% হয়েছে।")
                }
            }
        }
    }

    companion object {
        const val EXTRA_COMMAND = "ultron_command"
        const val EXTRA_WAKE_ACTIVATED = "ultron_wake_activated"
        const val EXTRA_LANGUAGE = "ultron_recognition_language"
        const val ACTION_STOP_LIVE = "com.ultronai.assistant.STOP_LIVE_CONVERSATION"
        private const val CHANNEL = "ultron_wake_silent_v2"
        private const val BATTERY_CHANNEL = "ultron_battery_alerts_v1"
        private const val NOTIFICATION_ID = 7101
    }

    override fun onCreate() {
        super.onCreate()
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ULTRON:WakeWord").apply {
            setReferenceCounted(false)
            acquire()
        }
        createChannel()
        createBatteryChannel()
        ContextCompat.registerReceiver(
            this, batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED),
            ContextCompat.RECEIVER_EXPORTED
        )
        startForeground(NOTIFICATION_ID, notification("“Hey Siri” / “Hi Siri” / “Hey Ultron” শোনার জন্য প্রস্তুত"))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_LIVE) {
            liveConversationActive = false
            wakeHandled = false
            updateNotification("Wake Word standby চালু। “হাই সিরি” বা “হে সিরি” বলুন।")
            return START_STICKY
        }
        val requestedLanguage = intent?.getStringExtra(EXTRA_LANGUAGE)
        if (requestedLanguage == "bn-BD" || requestedLanguage == "en-US") {
            activeLocale = requestedLanguage
            if (listening) {
                recognizer?.cancel()
                scheduleRestart()
                updateNotification(if (activeLocale == "bn-BD") "বাংলা ভয়েস রিকগনিশন চালু" else "English voice recognition enabled")
                return START_STICKY
            }
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            updateNotification("এই ফোনে Speech Recognition পাওয়া যায়নি")
            stopSelf()
            return START_NOT_STICKY
        }
        if (listening) return START_STICKY
        listening = true
        // Preserve the language selected in Settings when the service starts.
        awaitingCommand = false
        liveConversationActive = false
        wakeHandled = false
        startRecognition()
        return START_STICKY
    }

    private fun startRecognition() {
        if (!listening || restarting) return
        restarting = true
        handler.postDelayed({
            restarting = false
            if (!listening) return@postDelayed
            try {
                recognizer?.destroy()
                recognizer = SpeechRecognizer.createSpeechRecognizer(this).also {
                    it.setRecognitionListener(this)
                }
                val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, activeLocale)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, activeLocale)
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
                }
                suppressRecognitionStartBeep()
                recognizer?.startListening(i)
            } catch (_: Exception) {
                scheduleRestart()
            }
        }, 500)
    }

    // Briefly silence system/media output while Android's speech service starts listening.
    // Original stream levels are restored automatically; microphone capture is unaffected.
    private fun suppressRecognitionStartBeep() {
        val audio = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        beepMuteRestore?.let { beepHandler.removeCallbacks(it) }
        val systemVolume = audio.getStreamVolume(AudioManager.STREAM_SYSTEM)
        val musicVolume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        try {
            audio.setStreamVolume(AudioManager.STREAM_SYSTEM, 0, 0)
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)
        } catch (_: SecurityException) {
            return
        } catch (_: Exception) {
            return
        }
        val restore = Runnable {
            try {
                audio.setStreamVolume(AudioManager.STREAM_SYSTEM, systemVolume, 0)
                audio.setStreamVolume(AudioManager.STREAM_MUSIC, musicVolume, 0)
            } catch (_: Exception) { }
            beepMuteRestore = null
        }
        beepMuteRestore = restore
        beepHandler.postDelayed(restore, 700)
    }

    override fun onPartialResults(results: Bundle?) { inspect(results, false) }
    override fun onResults(results: Bundle?) {
        // Keep the selected language across successful utterances. Switching on
        // every result caused consecutive commands in the same language to fail.
        inspect(results, true)
        scheduleRestart()
    }

    private fun inspect(bundle: Bundle?, finalResult: Boolean) {
        val texts = bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) ?: return
        if (texts.isEmpty()) return
        val text = (texts.firstOrNull { containsWakePhrase(it) } ?: texts.firstOrNull())
            ?.trim().orEmpty()
        if (text.isBlank()) return
        val normalized = normalizeSpeech(text)
        if (!awaitingCommand && !wakeHandled) {
            updateNotification("শুনেছি: " + text.take(45))
        }
        val wake = containsWakePhrase(normalized)

        if (wake) {
            val command = text.replace(
                Regex("(?i)hi\\s*ultron|hey\\s*ultron|hey\\s*ultra|hey\\s*siri|hi\\s*siri|হেই\\s*আল্ট্রন|হে\\s*আল্ট্রন|হে\\s*আলট্রন|হে\\s*সিরি|হাই\\s*সিরি"),
                ""
            ).trim().trim(',', '.', '!', '?', '।')

            if (finalResult && !wakeHandled) {
                wakeHandled = true
                liveConversationActive = true
                activateLiveConversation(command.takeIf { it.isNotBlank() })
            } else if (finalResult && liveConversationActive && command.isNotBlank()) {
                sendCommand(command)
            }
            return
        }

        // After the wake phrase, keep the native recognizer alive and forward
        // each final utterance as a live-conversation turn until the user stops it.
        if (liveConversationActive && finalResult) {
            val stopPhrase = normalized.replace(" ", "")
            if (stopPhrase in setOf("stopconversation", "stoplistening", "কথাবন্ধ", "কথাবলাবন্ধ", "লাইভবন্ধ", "কনভারসেশনবন্ধ")) {
                liveConversationActive = false
                wakeHandled = false
                sendLiveConversationStopped()
            } else {
                sendCommand(text)
            }
        }
    }

    private fun normalizeSpeech(value: String): String =
        value.lowercase(Locale.ROOT)
            .replace(Regex("[\\p{Punct}।,!?]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    private fun containsWakePhrase(value: String): Boolean {
        val normalized = normalizeSpeech(value)
        return normalized.contains("hey ultron") ||
            normalized.contains("hi ultron") ||
            normalized.contains("hey ultra") ||
            normalized.contains("hey siri") ||
            normalized.contains("hi siri") ||
            normalized.contains("হেই আল্ট্রন") ||
            normalized.contains("হে আল্ট্রন") ||
            normalized.contains("হে আলট্রন") ||
            normalized.contains("হে সিরি") ||
            normalized.contains("হাই সিরি")
    }

    private fun activateLiveConversation(command: String?) {
        val launch = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(EXTRA_WAKE_ACTIVATED, true)
            if (!command.isNullOrBlank()) putExtra(EXTRA_COMMAND, command)
        }
        updateNotification("Wake Word শনাক্ত হয়েছে। Live Conversation চালু। আপনার কথা শুনছি।")
        startActivity(launch)
        awaitingCommand = false
        commandTimeoutHandler.removeCallbacksAndMessages(null)
    }

    private fun sendCommand(command: String) {
        if (command.isBlank()) return
        val launch = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(EXTRA_COMMAND, command)
        }
        startActivity(launch)
        updateNotification("Live Conversation চালু।")
    }

    private fun sendLiveConversationStopped() {
        val launch = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(EXTRA_WAKE_ACTIVATED, false)
        }
        startActivity(launch)
        updateNotification("Wake Word standby চালু। “হাই সিরি” বলুন।")
    }

    private fun scheduleRestart() {
        if (!listening) return
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({
            startRecognition()
        }, 900)
    }

    override fun onError(error: Int) {
        // Drop stale command state after recognizer failures.
        if (!liveConversationActive) wakeHandled = false
        awaitingCommand = false
        commandTimeoutHandler.removeCallbacksAndMessages(null)
        if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
            // Keep the current locale before switching. Resetting to en-US first made
            // every retry choose bn-BD, so English recognition never got a fair retry.
            activeLocale = if (activeLocale == "en-US") "bn-BD" else "en-US"
        }
        val reason = when (error) {
            SpeechRecognizer.ERROR_AUDIO -> "মাইক্রোফোন অডিও সমস্যা"
            SpeechRecognizer.ERROR_CLIENT -> "Speech client বন্ধ হয়েছে"
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "মাইক্রোফোন অনুমতি নেই"
            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "ইন্টারনেট/সার্ভার সমস্যা"
            SpeechRecognizer.ERROR_NO_MATCH -> "কথা শনাক্ত হয়নি"
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Speech service ব্যস্ত"
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "কোনো কথা শোনা যায়নি"
            else -> "Speech error: " + error
        }
        updateNotification(reason)
        scheduleRestart()
    }
    override fun onReadyForSpeech(params: Bundle?) {
        updateNotification(if (awaitingCommand) "আপনার কমান্ড শুনছে" else "“Hey Siri” / “Hi Siri” / “Hey Ultron” শুনছে")
    }
    override fun onBeginningOfSpeech() {}
    override fun onRmsChanged(rmsdB: Float) {}
    override fun onBufferReceived(buffer: ByteArray?) {}
    override fun onEndOfSpeech() {}
    override fun onEvent(eventType: Int, params: Bundle?) {}

    private fun createBatteryChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(
                BATTERY_CHANNEL, "ULTRON AI Battery Alerts", NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Low battery and fully charged notifications"
                enableVibration(true)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    @SuppressLint("NotificationPermission")
    private fun sendBatteryAlert(title: String, message: String) {
        // Battery alerts are optional; do not post them when Android 13+ notification
        // permission has not been granted.
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return

        val open = PendingIntent.getActivity(
            this, 1, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val alert = NotificationCompat.Builder(this, BATTERY_CHANNEL)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        getSystemService(NotificationManager::class.java).notify(
            (System.currentTimeMillis() % Int.MAX_VALUE).toInt(), alert
        )
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL, "ULTRON AI Wake Word", NotificationManager.IMPORTANCE_LOW).apply {
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun notification(message: String): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("ULTRON AI")
            .setContentText(message)
            .setContentIntent(open)
            .setOngoing(true)
            .build()
    }

    @SuppressLint("NotificationPermission")
    private fun updateNotification(message: String) {
        // This is the ongoing foreground-service notification. Android keeps foreground
        // service visibility in system task management even when drawer notifications are denied.
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(message))
    }

    override fun onDestroy() {
        listening = false
        liveConversationActive = false
        try { unregisterReceiver(batteryReceiver) } catch (_: Exception) {}
        handler.removeCallbacksAndMessages(null)
        beepMuteRestore?.let { beepHandler.removeCallbacks(it) }
        beepMuteRestore = null
        beepHandler.removeCallbacksAndMessages(null)
        commandTimeoutHandler.removeCallbacksAndMessages(null)
        recognizer?.destroy()
        recognizer = null
        if (wakeLock?.isHeld == true) wakeLock?.release()
        wakeLock = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}