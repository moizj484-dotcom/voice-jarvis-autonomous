package com.voicejarvis

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

object Brain {
    lateinit var app: Context
    private var tts: TextToSpeech? = null
    @Volatile private var ttsReady = false
    @Volatile var onState: (String) -> Unit = {}
    @Volatile var listenOnce: () -> String? = { null }
    @Volatile var sync: SyncClient? = null
    val running = AtomicBoolean(false)

    private val YES = listOf("haan", "han", "yes", "yeah", "ji", "ok", "okay", "theek", "kar do", "kardo", "sure", "ہاں", "جی", "ٹھیک", "کر دو")
    private val NO = listOf("nahi", "nahin", "no", "nope", "cancel", "mat", "نہیں", "مت")

    fun init(ctx: Context) {
        app = ctx.applicationContext
        if (tts == null) tts = TextToSpeech(app) { ttsReady = it == TextToSpeech.SUCCESS }
    }

    fun shutdown() {
        try { tts?.stop(); tts?.shutdown() } catch (_: Exception) {}
        tts = null
        ttsReady = false
    }

    fun isYes(t: String): Boolean {
        val s = t.lowercase()
        return NO.none { s.contains(it) } && YES.any { s.contains(it) }
    }

    fun speakWait(text: String, lang: String) {
        val t = tts ?: return
        if (!ttsReady || text.isBlank()) return
        val r = t.setLanguage(if (lang == "ur") Locale("ur", "PK") else Locale.US)
        if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) t.setLanguage(Locale.US)
        val latch = CountDownLatch(1)
        t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) { latch.countDown() }
            @Deprecated("Deprecated in Java") override fun onError(utteranceId: String?) { latch.countDown() }
        })
        onState("Speaking")
        t.speak(text, TextToSpeech.QUEUE_FLUSH, null, UUID.randomUUID().toString())
        latch.await(40, TimeUnit.SECONDS)
        onState("Idle")
    }

    fun announce(text: String) {
        if (running.get()) return
        Thread {
            val ur = Regex("[\\u0600-\\u06FF]").containsMatchIn(text)
            speakWait(text, if (ur) "ur" else "en")
        }.start()
    }

    /** Full pipeline for one utterance: route -> (confirm) -> execute -> speak. Call from a background thread. */
    fun handle(text: String) {
        if (!running.compareAndSet(false, true)) return
        try {
            onState("Thinking")
            val cmd = Gemini.route(app, text)
            if (cmd.intent == "stop") { speakWait(cmd.reply, cmd.lang); return }
            val needs = cmd.confirm || cmd.intent in setOf("call", "sms", "whatsapp_send", "whatsapp_reply")
            if (needs) {
                val q = if (cmd.confirm && cmd.reply.isNotBlank()) cmd.reply
                        else if (cmd.lang == "ur") "کیا میں یہ کر دوں؟ ہاں یا نہیں" else "Should I go ahead? Yes or no."
                speakWait(q, cmd.lang)
                onState("Listening")
                val ans = listenOnce()
                if (ans == null || !isYes(ans)) { speakWait(if (cmd.lang == "ur") "ٹھیک ہے، منسوخ" else "Okay, cancelled.", cmd.lang); return }
            }
            onState("Executing")
            val result = Actions.execute(app, cmd)
            AppDb.get(app).dao().insertHistory(HistoryEntity(ts = System.currentTimeMillis(), heard = text, intent = cmd.intent, result = result))
            val say = if (cmd.intent == "whatsapp_read") result else if (needs) result else cmd.reply.ifBlank { result }
            speakWait(say, if (cmd.intent == "whatsapp_read" || needs) (if (Regex("[\\u0600-\\u06FF]").containsMatchIn(say)) "ur" else "en") else cmd.lang)
        } catch (e: IllegalStateException) {
            speakWait(if (e.message == "NO_API_KEY") "Please add your Gemini key in the app." else "Something went wrong.", "en")
        } catch (e: Exception) {
            speakWait("Sorry, something went wrong.", "en")
        } finally {
            running.set(false)
            onState("Idle")
        }
    }
}
