package com.voicejarvis

import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.Settings
import android.telephony.SmsManager

object Actions {
    // An active AccessibilityService may start activities from the background on Android 10+.
    private fun launch(ctx: Context, i: Intent) {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        (JarvisAccessibilityService.instance ?: ctx).startActivity(i)
    }

    private fun a11y() = JarvisAccessibilityService.instance

    fun resolveNumber(ctx: Context, name: String): String? {
        if (Regex("^[+0-9 ()-]{6,}$").matches(name.trim())) return name.filter { it.isDigit() || it == '+' }
        val q = AppDb.get(ctx).dao().alias(name.lowercase())?.value ?: name
        ctx.contentResolver.query(Phone.CONTENT_URI, arrayOf(Phone.NUMBER), "${Phone.DISPLAY_NAME} LIKE ?", arrayOf("%$q%"), null)?.use {
            if (it.moveToFirst()) return it.getString(0)
        }
        return null
    }

    private fun waDigits(ctx: Context, raw: String): String {
        val d = raw.filter { it.isDigit() }
        return when {
            raw.trim().startsWith("+") -> d
            d.startsWith("00") -> d.drop(2)
            d.startsWith("0") -> Secure.countryCode(ctx) + d.drop(1)
            else -> d
        }
    }

    fun execute(ctx: Context, c: Cmd): String = when (c.intent) {
        "call" -> {
            val n = resolveNumber(ctx, c.target)
            if (n == null) "Contact ${c.target} not found" else { launch(ctx, Intent(Intent.ACTION_CALL, Uri.parse("tel:$n"))); "Calling ${c.target}" }
        }
        "sms" -> {
            val n = resolveNumber(ctx, c.target)
            if (n == null) "Contact ${c.target} not found" else {
                val sm = ctx.getSystemService(SmsManager::class.java)
                sm.sendMultipartTextMessage(n, null, sm.divideMessage(c.value), null, null); "Message sent"
            }
        }
        "whatsapp_send" -> whatsappSend(ctx, c.target, c.value)
        "whatsapp_read" -> {
            val r = WaInbox.recent(3)
            if (r.isEmpty()) "No new WhatsApp messages" else r.joinToString(". ") { "${it.sender} says ${it.text}" }
        }
        "whatsapp_reply" -> {
            val last = WaInbox.last()
            if (last == null) "Nobody to reply to" else if (WaInbox.sendReply(ctx, last, c.value)) "Replied to ${last.sender}" else "Could not reply from the notification"
        }
        "open_app" -> openApp(ctx, c.target)
        "instagram" -> instagram(ctx, c.value)
        "wifi" -> toggle(ctx, Settings.Panel.ACTION_WIFI, c.value, "Wi-Fi")
        "bluetooth" -> toggle(ctx, Settings.ACTION_BLUETOOTH_SETTINGS, c.value, "Bluetooth")
        "flashlight" -> {
            val cm = ctx.getSystemService(CameraManager::class.java)
            val id = cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
            if (id == null) "No flashlight" else { cm.setTorchMode(id, c.value.lowercase() == "on"); "Flashlight ${c.value}" }
        }
        "volume" -> volume(ctx, c.value)
        "alarm" -> {
            val p = c.value.split(":")
            val i = Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, p[0].trim().toInt())
                .putExtra(AlarmClock.EXTRA_MINUTES, p.getOrNull(1)?.trim()?.toInt() ?: 0)
                .putExtra(AlarmClock.EXTRA_MESSAGE, c.target).putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            launch(ctx, i); "Alarm set for ${c.value}"
        }
        "set_alias" -> { AppDb.get(ctx).dao().upsertAlias(AliasEntity(c.target.lowercase(), "any", c.value)); "Saved" }
        "forward_to_pc" -> if (Brain.sync?.sendToPc(c.value) == true) "Sent to PC" else "PC is not connected"
        else -> ""
    }

    private fun whatsappSend(ctx: Context, who: String, msg: String): String {
        val n = resolveNumber(ctx, who) ?: return "Contact $who not found"
        val uri = Uri.parse("https://wa.me/${waDigits(ctx, n)}?text=${Uri.encode(msg)}")
        launch(ctx, Intent(Intent.ACTION_VIEW, uri).setPackage("com.whatsapp"))
        val a = a11y() ?: return "Opened chat. Enable the accessibility service to send automatically"
        return if (a.clickByText("Send", "بھیجیں", "send", timeoutMs = 8000)) "Message sent to $who" else "Opened chat but could not press send"
    }

    private fun openApp(ctx: Context, name: String): String {
        val q = AppDb.get(ctx).dao().alias(name.lowercase())?.value ?: name
        val pm = ctx.packageManager
        val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val ri = pm.queryIntentActivities(main, 0).firstOrNull { it.loadLabel(pm).toString().contains(q, true) } ?: return "Could not find $name"
        val li = pm.getLaunchIntentForPackage(ri.activityInfo.packageName) ?: return "Could not open $name"
        launch(ctx, li); return "Opened $name"
    }

    private fun instagram(ctx: Context, action: String): String {
        val a = a11y() ?: return "Please enable the accessibility service"
        val a0 = action.lowercase()
        if (a0 == "open" || a0 == "reels") {
            val li = ctx.packageManager.getLaunchIntentForPackage("com.instagram.android") ?: return "Instagram is not installed"
            launch(ctx, li); Thread.sleep(2500)
            if (a0 == "reels") a.clickByText("Reels", timeoutMs = 5000)
            return "Instagram $a0"
        }
        return when (a0) {
            "next" -> { a.swipeFeed(1); "Next reel" }
            "previous" -> { a.swipeFeed(-1); "Previous reel" }
            "like" -> if (a.clickByText("Like", "Liked", timeoutMs = 2500)) "Liked" else { a.doubleTapCenter(); "Liked" }
            "save" -> if (a.clickByText("Add to saved", "Save", timeoutMs = 2500)) "Saved" else "Could not find save"
            "comments" -> if (a.clickByText("Comment", timeoutMs = 2500)) "Comments open" else "Could not find comments"
            else -> "Unknown Instagram action"
        }
    }

    // Android 10+ forbids apps from flipping Wi-Fi/Bluetooth directly, so we open the system panel and operate its switch.
    private fun toggle(ctx: Context, action: String, value: String, label: String): String {
        val a = a11y() ?: return "Please enable the accessibility service"
        val on = value.lowercase() == "on"
        launch(ctx, Intent(action)); Thread.sleep(900)
        val ok = a.setFirstSwitch(on)
        a.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
        return if (ok) "$label ${if (on) "on" else "off"}" else "Could not change $label"
    }

    private fun volume(ctx: Context, v: String): String {
        val am = ctx.getSystemService(AudioManager::class.java)
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        val s = v.trim().lowercase()
        if (s == "mute") { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, 0); return "Muted" }
        val pct = if (s.startsWith("+") || s.startsWith("-")) (cur * 100 / max) + s.toInt() else s.toInt()
        am.setStreamVolume(AudioManager.STREAM_MUSIC, (pct.coerceIn(0, 100) * max / 100), 0)
        return "Volume ${pct.coerceIn(0, 100)} percent"
    }
}
