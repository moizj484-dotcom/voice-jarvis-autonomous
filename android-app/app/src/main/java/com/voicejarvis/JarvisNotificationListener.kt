package com.voicejarvis

import android.app.Notification
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

data class WaMessage(val sender: String, val text: String, val reply: Notification.Action?)

object WaInbox {
    val messages = ArrayDeque<WaMessage>()
    @Synchronized fun add(m: WaMessage) { messages.addLast(m); while (messages.size > 20) messages.removeFirst() }
    @Synchronized fun recent(n: Int = 3) = messages.toList().takeLast(n)
    @Synchronized fun last(): WaMessage? = messages.lastOrNull()

    fun sendReply(ctx: Context, m: WaMessage, text: String): Boolean {
        val act = m.reply ?: return false
        val inputs = act.remoteInputs ?: return false
        val fill = Intent()
        val b = Bundle()
        inputs.forEach { b.putCharSequence(it.resultKey, text) }
        RemoteInput.addResultsToIntent(inputs, fill, b)
        return try { act.actionIntent.send(ctx, 0, fill); true } catch (e: Exception) { false }
    }
}

class JarvisNotificationListener : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName != "com.whatsapp" && sbn.packageName != "com.whatsapp.w4b") return
        val n = sbn.notification
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val title = n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: return
        val text = n.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: return
        if (text.contains("new messages", true) || title == "WhatsApp") return
        val reply = n.actions?.firstOrNull { a -> a.remoteInputs?.isNotEmpty() == true }
        WaInbox.add(WaMessage(title, text, reply))
        if (Secure.autoReadWhatsApp(applicationContext)) Brain.announce("Message from $title. $text")
    }
}
