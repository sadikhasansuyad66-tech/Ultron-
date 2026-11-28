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

    companion object {
        const val EXTRA_COMMAND = "ultron_command"
        private const val CHANNEL = "ultron_wake"
        private const val NOTIFICATION_ID = 7101
    }

    override fun onCreate() {
        super.onCreate()
        createChannel()
        startForeground(NOTIFICATION_ID, notification("“Hey Ultron” শোনার জন্য প্রস্তুত"))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        listening = true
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
                recognizer = SpeechRecognizer.createSpeechRecognizer(this).also { it.setRecognitionListener(this) }
                val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, "bn-BD")
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "bn-BD")
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                }
                recognizer?.startListening(i)
            } catch (_: Exception) { scheduleRestart() }
        }, 500)
    }

    override fun onPartialResults(results: Bundle?) { inspect(results) }
    override fun onResults(results: Bundle?) { inspect(results); scheduleRestart() }

    private fun inspect(bundle: Bundle?) {
        val texts = bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) ?: return
        val text = texts.firstOrNull()?.trim().orEmpty()
        if (text.isBlank()) return
        val normalized = text.lowercase(Locale.ROOT)
        val wake = normalized.contains("hey ultron") || normalized.contains("হেই আলট্রন") ||
            normalized.contains("হে আলট্রন") || normalized.contains("হেই আল্ট্রন")
        if (wake) {
            val command = text.replace(Regex("(?i)hey\\s*ultron|হেই\\s*আলট্রন|হে\\s*আলট্রন|হেই\\s*আল্ট্রন"), "").trim()
            if (command.isNotBlank()) {
                val launch = Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    putExtra(EXTRA_COMMAND, command)
                }
                startActivity(launch)
                awaitingCommand = false
            } else {
                awaitingCommand = true
                updateNotification("জি, বলুন কী করতে হবে")
            }
        } else if (awaitingCommand && text.isNotBlank()) {
            awaitingCommand = false
            val launch = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra(EXTRA_COMMAND, text)
            }
            startActivity(launch)
        }
    }

    private fun scheduleRestart() {
        if (!listening) return
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({ startRecognition() }, 900)
    }

    override fun onError(error: Int) { scheduleRestart() }
    override fun onReadyForSpeech(params: Bundle?) { updateNotification("“Hey Ultron” শুনছে") }
    override fun onBeginningOfSpeech() {}
    override fun onRmsChanged(rmsdB: Float) {}
    override fun onBufferReceived(buffer: ByteArray?) {}
    override fun onEndOfSpeech() {}
    override fun onEvent(eventType: Int, params: Bundle?) {}

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL, "ULTRON AI Wake Word", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun notification(message: String): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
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
