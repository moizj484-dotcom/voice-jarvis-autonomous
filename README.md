# Voice Jarvis — voice-only autonomous assistant (Windows + Android)

Zero server cost. Everything is stored locally; the only network calls go to Google Gemini (with **your own free key**), Microsoft Edge TTS, and (optionally) Surge/Vercel when deploying an app.

```
windows-agent/   Python 3.11+ agent: floating orb, STT/TTS, OS tools, build-and-deploy engine, installer scripts
landing-page/    React + Vite + Tailwind download website (deploy to Vercel)
android-app/     Kotlin + Compose companion: accessibility automation, WhatsApp/Instagram, setup wizard
.github/workflows/build-releases.yml   Tag push -> VoiceAssistantSetup.exe + app-release.apk on GitHub Releases
```

## For end users
Download page: https://moizj484-dotcom.github.io/voice-jarvis-autonomous/  
Latest releases: https://github.com/moizj484-dotcom/voice-jarvis-autonomous/releases/latest

1. Get a free Gemini key: https://aistudio.google.com/apikey
2. **Windows:** run `VoiceAssistantSetup.exe`, paste the key. First launch downloads the speech model (~500 MB) once. Say "Jarvis, Chrome kholo", or click the orb and speak.
   To build apps by voice you need Node.js 18+ (https://nodejs.org) and a one-time Surge/Vercel login (Settings → "One-click CLI login").
3. **Android:** install `app-release.apk`, follow the wizard (permissions, Accessibility, Notification access, overlay, and "Allow restricted settings" on Android 13+). Tap the orb to talk.
4. **Linking phone and PC:** same Wi-Fi/hotspot. Type the 6-character pairing code shown in the Windows Settings into the Android app (and optionally the PC's local IP shown in Settings if mDNS auto-discovery is blocked by your router). Then "phone par Ali ko call karo" on the PC, or "laptop par ..." on the phone, is forwarded over the local WebSocket.

## For developers
Windows: `cd windows-agent && pip install -r requirements.txt && python main.py`
Installer: `build_installer.bat` (needs PyInstaller + Inno Setup 6) → `installer_output/VoiceAssistantSetup.exe`
Android: open `android-app/` in Android Studio (Hedgehog+/JDK 17) or run `gradle assembleRelease` (Gradle 8.9). The release APK is debug-signed so it installs directly; use your own keystore for the Play Store.
Release: `git tag v1.0.0 && git push --tags`.

## Known limits (please read)
- This code was written without a Windows machine, Android device, or network, so **it has not been run end-to-end**. Python files compile; Kotlin/Gradle were not built. Expect to fix small issues on first build.
- Android cannot toggle Wi-Fi/Bluetooth silently since Android 10; Jarvis opens the system panel and taps the switch via Accessibility.
- Android speech recognition handles one language per request (Urdu or English, chosen in setup). Urdu voice replies need the Urdu voice installed in Google Text-to-Speech.
- Instagram/WhatsApp labels change between app versions and languages; matching is by text/description, so occasional misses are expected.
- The Android orb is tap-to-talk (no always-on wake word) to protect battery and comply with Android microphone rules. Windows listens continuously for the wake word "Jarvis" (or always, if enabled).
- AI-generated web apps are not guaranteed to be bug-free; the self-healing loop tries up to 5 fixes.
