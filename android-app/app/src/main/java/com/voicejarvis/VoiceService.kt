package com.voicejarvis

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.sin

class OrbView(ctx: Context) : View(ctx) {
    @Volatile var state = "Idle"
    @Volatile var level = 0f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val colors = mapOf("Idle" to "#3b82f6", "Listening" to "#22c55e", "Thinking" to "#a855f7",
        "Executing" to "#f59e0b", "Speaking" to "#06b6d4")

    override fun onDraw(c: Canvas) {
        val t = System.currentTimeMillis() / 300.0
        val pulse = (0.5 + 0.5 * sin(t * (if (state == "Thinking" || state == "Executing") 3 else 1))).toFloat()
        val base = Color.parseColor(colors[state] ?: "#3b82f6")
        val cx = width / 2f; val cy = height / 2f
        val r = width * 0.22f + width * 0.04f * pulse + (if (state == "Listening" || state == "Speaking") width * 0.15f * level else 0f)
        paint.color = base; paint.alpha = 70
        c.drawCircle(cx, cy, r * 1.7f, paint)
        paint.alpha = 255
        c.drawCircle(cx, cy, r, paint)
        level *= 0.92f
        if (state == "Idle") postInvalidateDelayed(50) else postInvalidateOnAnimation()
    }
}

class VoiceService : Service() {
    companion object {
        const val ACTION_LISTEN = "com.voicejarvis.LISTEN"
        const val ACTION_RELOAD = "com.voicejarvis.RELOAD"
        const val ACTION_STOP = "com.voicejarvis.STOP"
        private const val CHANNEL = "jarvis"
        @Volatile var isRunning = false
        @Volatile var syncStatus = "Not started"
    }

    private val main = Handler(Looper.getMainLooper())
    private var orb: OrbView? = null
    private var wm: WindowManager? = null
    private var sync: SyncClient? = null

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        Brain.init(this)
        Brain.onState = { s -> orb?.state = s }
        Brain.listenOnce = { listenOnce() }
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Voice Jarvis", NotificationManager.IMPORTANCE_LOW))
        val openPi = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val pi = PendingIntent.getService(this, 1, Intent(this, VoiceService::class.java).setAction(ACTION_LISTEN),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Voice Jarvis is ready")
            .setContentText("Tap the orb or the Listen button to talk")
            .setContentIntent(openPi)
            .addAction(Notification.Action.Builder(Icon.createWithResource(this, android.R.drawable.ic_btn_speak_now), "Listen", pi).build())
            .build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE) else startForeground(1, n)
        addOrb()
        startSync()
    }

    private fun startSync() {
        sync?.stop()
        sync = SyncClient(
            this,
            Secure.pairToken(this),
            Secure.pcHost(this),
            onStatus = { s -> syncStatus = s },
            onCommand = { text -> Thread { Brain.handle(text) }.start() },
        ).also { it.start() }
        Brain.sync = sync
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_LISTEN -> listenAndHandle()
            ACTION_RELOAD -> {
                if (orb == null) addOrb()
                startSync()
            }
            ACTION_STOP -> {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
        }
        return START_STICKY
    }

    private fun listenAndHandle() {
        if (Brain.running.get()) return
        Thread {
            Brain.onState("Listening")
            val text = listenOnce()
            if (text.isNullOrBlank()) Brain.onState("Idle") else Brain.handle(text)
        }.start()
    }

    private fun addOrb() {
        if (!Settings.canDrawOverlays(this)) return
        val v = OrbView(this)
        val lp = WindowManager.LayoutParams(170, 170, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT)
        lp.gravity = Gravity.BOTTOM or Gravity.END; lp.x = 24; lp.y = 220
        var sx = 0f; var sy = 0f; var ox = 0; var oy = 0; var moved = false
        v.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { sx = e.rawX; sy = e.rawY; ox = lp.x; oy = lp.y; moved = false }
                MotionEvent.ACTION_MOVE -> {
                    if (abs(e.rawX - sx) > 12 || abs(e.rawY - sy) > 12) moved = true
                    lp.x = ox - (e.rawX - sx).toInt(); lp.y = oy - (e.rawY - sy).toInt()   // gravity END/BOTTOM: offsets grow inward
                    wm?.updateViewLayout(v, lp)
                }
                MotionEvent.ACTION_UP -> if (!moved) listenAndHandle()
            }
            true
        }
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        wm?.addView(v, lp)
        orb = v
    }

    /** Blocks the calling (background) thread until one utterance is recognised. Returns null on silence/error. */
    private fun listenOnce(): String? {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) return null
        val latch = CountDownLatch(1)
        var result: String? = null
        var recognizer: SpeechRecognizer? = null
        val lang = Secure.sttLang(this)
        main.post {
            try {
                val sr = SpeechRecognizer.createSpeechRecognizer(this)
                recognizer = sr
                sr.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(p: Bundle?) {}
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) { orb?.level = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f) }
                    override fun onBufferReceived(b: ByteArray?) {}
                    override fun onEndOfSpeech() {}
                    override fun onError(error: Int) { latch.countDown(); sr.destroy() }
                    override fun onResults(r: Bundle?) {
                        result = r?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                        latch.countDown(); sr.destroy()
                    }
                    override fun onPartialResults(p: Bundle?) {}
                    override fun onEvent(t: Int, p: Bundle?) {}
                })
                sr.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, lang))
            } catch (_: Exception) {
                latch.countDown()
            }
        }
        val finished = latch.await(20, TimeUnit.SECONDS)
        if (!finished) {
            main.post { try { recognizer?.destroy() } catch (_: Exception) {} }
        }
        return result
    }

    override fun onDestroy() {
        isRunning = false
        syncStatus = "Stopped"
        sync?.stop()
        Brain.shutdown()
        orb?.let { try { wm?.removeView(it) } catch (_: Exception) {} }
        super.onDestroy()
    }
}
