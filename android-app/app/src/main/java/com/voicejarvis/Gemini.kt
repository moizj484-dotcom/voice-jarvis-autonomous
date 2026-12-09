package com.voicejarvis

import android.content.Context
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class Cmd(val intent: String, val target: String, val value: String, val reply: String, val confirm: Boolean, val lang: String)

object Gemini {
    private val http = OkHttpClient.Builder().callTimeout(40, TimeUnit.SECONDS).build()
    private val INTENTS = listOf("call", "sms", "whatsapp_send", "whatsapp_read", "whatsapp_reply", "open_app", "instagram",
        "wifi", "bluetooth", "flashlight", "volume", "alarm", "set_alias", "forward_to_pc", "chat", "stop")

    private const val SYSTEM = """You are Jarvis, a voice-only Android assistant. The user speaks Urdu, English or mixed Roman Urdu/English; speech-to-text may be noisy.
Return ONE command as JSON.
call: target = contact name or phone number. sms: target = contact, value = message text.
whatsapp_send: target = contact, value = message. whatsapp_read: read recent WhatsApp messages aloud. whatsapp_reply: value = reply text for the latest WhatsApp sender.
open_app: target = app name. instagram: value = one of open, reels, next, previous, like, save, comments.
wifi / bluetooth / flashlight: value = on or off. volume: value = 0-100, +10, -10, mute. alarm: value = 24h time HH:mm, target = label.
set_alias: target = nickname, value = real contact name or app name.
forward_to_pc: the request is for the user's Windows PC (build a website, open something on laptop); value = request as a clear English sentence.
chat: just answer. stop: cancel.
Set confirm=true for call, sms, whatsapp_send and whatsapp_reply; then reply must be a short confirmation question.
reply = one short sentence to speak. If the user used Urdu or Roman Urdu, write reply in Urdu script with lang="ur"; for English use lang="en"."""

    private fun schema(): JSONObject {
        fun s(t: String = "STRING") = JSONObject().put("type", t)
        return JSONObject().put("type", "OBJECT").put("properties", JSONObject()
            .put("intent", s().put("enum", JSONArray(INTENTS)))
            .put("target", s()).put("value", s()).put("reply", s())
            .put("confirm", s("BOOLEAN"))
            .put("lang", s().put("enum", JSONArray(listOf("ur", "en")))))
            .put("required", JSONArray(listOf("intent", "reply", "confirm", "lang")))
    }

    fun route(ctx: Context, text: String): Cmd {
        val key = Secure.apiKey(ctx)
        if (key.isBlank()) throw IllegalStateException("NO_API_KEY")
        val body = JSONObject()
            .put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", SYSTEM))))
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", text)))))
            .put("generationConfig", JSONObject().put("temperature", 0.1)
                .put("responseMimeType", "application/json").put("responseSchema", schema()))
            .toString().toRequestBody("application/json".toMediaType())
        val req = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent")
            .header("x-goog-api-key", key).post(body).build()
        var attempt = 0
        while (true) {
            http.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if ((resp.code == 429 || resp.code == 503) && attempt < 2) { attempt++; Thread.sleep(8000L * attempt); return@use }
                if (!resp.isSuccessful) throw IllegalStateException("Gemini HTTP ${resp.code}")
                val cands = JSONObject(raw).optJSONArray("candidates") ?: throw IllegalStateException("Empty Gemini response")
                if (cands.length() == 0) throw IllegalStateException("Empty Gemini response")
                val txt = cands.getJSONObject(0)
                    .getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text")
                val j = JSONObject(txt)
                return Cmd(j.optString("intent", "chat"), j.optString("target"), j.optString("value"),
                    j.optString("reply"), j.optBoolean("confirm"), j.optString("lang", "en"))
            }
        }
    }
}
