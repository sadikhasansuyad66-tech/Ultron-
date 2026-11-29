package com.ultronai.assistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.app.NotificationCompat
import java.util.Locale

class WakeWordService : Service(), RecognitionListener {
    private var recognizer: SpeechRecognizer? = null
    private val handler = Handler(Looper.getMainLooper())
    private var listening = false
    private var awaitingCommand = false
    private var restarting = false
    private var activeLocale = "en-US"
    private var wakeHandled = false

    companion object {
        const val EXTRA_COMMAND = "ultron_command"
        private const val CHANNEL = "ultron_wake_silent_v2"
        private const val NOTIFICATION_ID = 7101
    }

    override fun onCreate() {
        super.onCreate()
        createChannel()
        startForeground(NOTIFICATION_ID, notification("“Hi Siri” শোনার জন্য প্রস্তুত"))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            updateNotification("এই ফোনে Speech Recognition পাওয়া যায়নি")
            stopSelf()
            return START_NOT_STICKY
        }
        listening = true
        activeLocale = "en-US"
        awaitingCommand = false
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
                recognizer?.startListening(i)
            } catch (_: Exception) {
                scheduleRestart()
            }
        }, 500)
    }

    override fun onPartialResults(results: Bundle?) { inspect(results) }
    override fun onResults(results: Bundle?) {
        inspect(results)
        scheduleRestart()
    }

    private fun inspect(bundle: Bundle?) {
        val texts = bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) ?: return
        val text = texts.firstOrNull()?.trim().orEmpty()
        if (text.isBlank()) return
        val normalized = text.lowercase(Locale.ROOT)
        if (!awaitingCommand && !wakeHandled) {
            updateNotification("শুনেছি: " + text.take(45))
        }
        val wake = normalized.contains("hey ultron") ||
            normalized.contains("hey altron") ||
            normalized.contains("হেই আলট্রন") ||
            normalized.contains("হে আলট্রন") ||
            normalized.contains("hi siri") ||
            normalized.contains("hey siri") ||
            normalized.contains("হাই সিরি") ||
            normalized.contains("হেই সিরি")

        if (wake && !wakeHandled) {
            wakeHandled = true
            val command = text.replace(
                Regex("(?i)hey\\s*ultron|hey\\s*altron|হেই\\s*আলট্রন|হে\\s*আলট্রন|hi\\s*siri|hey\\s*siri|হাই\\s*সিরি|হেই\\s*সিরি"),
                ""
            ).trim()
            if (command.isNotBlank()) {
                sendCommand(command)
            } else {
                awaitingCommand = true
                activeLocale = "bn-BD"
                updateNotification("জি, বলুন কী করতে হবে")
                scheduleRestart()
            }
            return
        }

        if (awaitingCommand && !wake) {
            awaitingCommand = false
            sendCommand(text)
        }
    }

    private fun sendCommand(command: String) {
        val launch = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(EXTRA_COMMAND, command)
        }
        startActivity(launch)
        awaitingCommand = false
        activeLocale = "en-US"
        wakeHandled = false
    }

    private fun scheduleRestart() {
        if (!listening) return
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({
            if (awaitingCommand) wakeHandled = false
            startRecognition()
        }, 900)
    }

    override fun onError(error: Int) {
        wakeHandled = false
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
        updateNotification(if (awaitingCommand) "আপনার কমান্ড শুনছে" else "“Hi Siri” শুনছে")
    }
    override fun onBeginningOfSpeech() {}
    override fun onRmsChanged(rmsdB: Float) {}
    override fun onBufferReceived(buffer: ByteArray?) {}
    override fun onEndOfSpeech() {}
    override fun onEvent(eventType: Int, params: Bundle?) {}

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

    private fun updateNotification(message: String) {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(message))
    }

    override fun onDestroy() {
        listening = false
        handler.removeCallbacksAndMessages(null)
        recognizer?.destroy()
        recognizer = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}