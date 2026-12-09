package com.voicejarvis

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme(colorScheme = darkColorScheme()) { Surface(Modifier.fillMaxSize()) { Wizard() } } }
    }
}

private class Step(val title: String, val body: String, val button: String, val manualConfirm: Boolean = false,
                    val done: () -> Boolean, val act: () -> Unit)

private fun runtimePerms(): Array<String> {
    val l = mutableListOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.READ_CONTACTS,
        Manifest.permission.CALL_PHONE, Manifest.permission.SEND_SMS)
    if (Build.VERSION.SDK_INT >= 33) l += Manifest.permission.POST_NOTIFICATIONS
    return l.toTypedArray()
}

private fun a11yEnabled(ctx: Context): Boolean {
    val s = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
    return s.contains(ctx.packageName + "/", true) && s.contains("JarvisAccessibilityService", true)
}

@Composable
private fun Wizard() {
    val ctx = LocalContext.current
    val act = ctx as ComponentActivity
    var tick by remember { mutableIntStateOf(0) }
    DisposableEffect(act) {
        val o = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) tick++ }
        act.lifecycle.addObserver(o)
        onDispose { act.lifecycle.removeObserver(o) }
    }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { tick++ }
    var apiKey by remember { mutableStateOf("") }
    var token by remember { mutableStateOf(Secure.pairToken(ctx)) }
    var pcHost by remember { mutableStateOf(Secure.pcHost(ctx)) }
    var lang by remember { mutableStateOf(Secure.sttLang(ctx)) }
    val hasKey = remember(tick) { Secure.apiKey(ctx).isNotBlank() }
    val running = remember(tick) { VoiceService.isRunning }
    val syncStatus = remember(tick) { VoiceService.syncStatus }

    LaunchedEffect(running) {
        while (running) {
            kotlinx.coroutines.delay(1500)
            tick++
        }
    }

    val steps = buildList {
        add(Step("1. Microphone, contacts, calls, SMS", "Jarvis needs these to hear you, find contacts, and place calls or texts after you say yes.",
            "Grant permissions", done = { runtimePerms().all { ContextCompat.checkSelfPermission(ctx, it) == PackageManager.PERMISSION_GRANTED } },
            act = { permLauncher.launch(runtimePerms()) }))
        if (Build.VERSION.SDK_INT >= 33) add(Step("2. Allow restricted settings",
            "Android 13+ blocks Accessibility and Notification access for apps installed outside the Play Store. Open App info, tap the ⋮ menu (top right), choose 'Allow restricted settings', then tick the box below.",
            "Open App info", manualConfirm = true, done = { Secure.get(ctx, "restricted_ok") == "1" },
            act = { act.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))) }))
        add(Step("3. Accessibility service", "Lets Jarvis tap buttons and scroll in WhatsApp and Instagram. Find 'Voice Jarvis' under Installed apps and turn it on.",
            "Open Accessibility settings", done = { a11yEnabled(ctx) },
            act = { act.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }))
        add(Step("4. Notification access", "Lets Jarvis read WhatsApp messages aloud and reply by voice. Turn on 'Voice Jarvis'.",
            "Open Notification access", done = { NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName) },
            act = { act.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }))
        add(Step("5. Display over other apps", "Shows the floating voice orb on top of other apps.",
            "Allow overlay", done = { Settings.canDrawOverlays(ctx) },
            act = { act.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}"))) }))
    }

    @Suppress("UNUSED_EXPRESSION") tick
    val doneFlags = steps.map { it.done() }
    val current = doneFlags.indexOfFirst { !it }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Voice Jarvis", style = MaterialTheme.typography.headlineMedium)
        Text("Let's set things up — one step at a time.", style = MaterialTheme.typography.bodyMedium)
        steps.forEachIndexed { i, s ->
            val done = doneFlags[i]
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text((if (done) "✓ " else "") + s.title, style = MaterialTheme.typography.titleMedium)
                    if (i == current) {
                        Text(s.body)
                        Button(onClick = s.act) { Text(s.button) }
                        if (s.manualConfirm) Row {
                            Checkbox(checked = Secure.get(ctx, "restricted_ok") == "1",
                                onCheckedChange = { Secure.put(ctx, "restricted_ok", if (it) "1" else "0"); tick++ })
                            Text("I allowed restricted settings", Modifier.padding(top = 12.dp))
                        }
                    }
                }
            }
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("6. Your free Gemini key", style = MaterialTheme.typography.titleMedium)
                Text("Get one free at aistudio.google.com/apikey. It is stored encrypted on this phone only.")
                OutlinedTextField(apiKey, { apiKey = it }, label = { Text(if (hasKey) "Saved — paste to replace" else "AIza…") },
                    visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(token, { token = it.trim().uppercase() }, label = { Text("PC pairing code (optional, from the Windows app)") },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(pcHost, { pcHost = it.trim() }, label = { Text("PC IP address (optional, e.g. 192.168.1.10)") },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                Text("Speech language")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(lang == "ur-PK", { lang = "ur-PK" }, label = { Text("اردو / Roman Urdu") })
                    FilterChip(lang == "en-US", { lang = "en-US" }, label = { Text("English") })
                }
            }
        }
        val ready = current == -1 && (hasKey || apiKey.isNotBlank())
        if (running) {
            Text("Service: Running · PC Sync: $syncStatus", style = MaterialTheme.typography.bodySmall)
        }
        Button(enabled = ready, modifier = Modifier.fillMaxWidth(), onClick = {
            if (apiKey.isNotBlank()) Secure.put(ctx, "gemini_key", apiKey.trim())
            Secure.put(ctx, "pair_token", token)
            Secure.put(ctx, "pc_host", pcHost)
            Secure.put(ctx, "stt_lang", lang)
            val svc = Intent(ctx, VoiceService::class.java).apply {
                if (VoiceService.isRunning) action = VoiceService.ACTION_RELOAD
            }
            ContextCompat.startForegroundService(ctx, svc)
            tick++
        }) { Text(if (running) "Save & reload Jarvis" else "Save and start Jarvis") }
        if (running) {
            OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = {
                ctx.startService(Intent(ctx, VoiceService::class.java).setAction(VoiceService.ACTION_STOP))
                tick++
            }) { Text("Stop Jarvis") }
        }
        if (!ready) Text("Finish every step and add your key to enable the button.", style = MaterialTheme.typography.bodySmall)
    }
}
