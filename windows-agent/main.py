import sys, threading, time
from PySide6.QtWidgets import QApplication
from jarvis import storage, llm, voice, tools, builder, ui
from jarvis.sync import SyncServer

WAKE = ("jarvis", "جارویس", "جاروس", "جارس", "service")
FAILURE_PREFIXES = ("i could not", "no matching", "file not found", "phone is not connected",
                    "unknown power", "invalid ", "brightness control is not supported")


class Assistant:
    def __init__(self, orb):
        self.orb = orb
        self.active_until = 0.0
        self.lock = threading.Lock()
        self.sync = SyncServer(storage.pairing_token(), self.handle_text)
        self.running = True

    def state(self, s): self.orb.state_changed.emit(s)

    def notify(self, msg): self.orb.notify_requested.emit("Voice Jarvis", msg)

    def say(self, text, lang="en"):
        self.state("Speaking")
        try:
            voice.speak(text, lang)
        finally:
            self.state("Idle")

    def confirm(self, question, lang) -> bool:
        self.say(question, lang)
        self.state("Listening")
        audio = voice.record_utterance(wait_timeout=8, on_level=self.orb.level_changed.emit)
        self.state("Idle")
        return bool(audio is not None and voice.is_yes(voice.transcribe(audio)))

    def execute(self, cmd) -> str:
        i, t, v = cmd.intent, cmd.target, cmd.value
        if i == "open_app": return tools.open_app(t)
        if i == "close_app": return tools.close_app(t)
        if i == "volume": return tools.set_volume(v)
        if i == "brightness": return tools.set_brightness(v)
        if i == "open_url": return tools.open_url(t)
        if i == "web_search": return tools.web_search(t)
        if i == "power": return tools.power(v)
        if i == "delete_file": return tools.delete_file(t)
        if i == "search_files":
            hits = tools.search_files(t)
            if hits: tools.os.startfile(hits[0]); return f"Opened {hits[0]}"
            return "No matching files"
        if i == "set_alias":
            storage.set_alias(t, "app", v); return "Saved"
        if i == "forward_to_phone":
            return "Sent to phone" if self.sync.send_to_phone(v) else "Phone is not connected"
        if i == "build_app":
            threading.Thread(target=self._build, args=(t, cmd.language), daemon=True).start()
            return "Building started"
        return ""

    def _build(self, idea, lang):
        def progress(msg):
            self.state("Executing")
            self.notify(msg)
        try:
            url = builder.build_and_deploy(idea, progress, tools.open_url)
            self.notify(f"Live at {url}")
            self.say("Your app is live and open in the browser." if lang == "en" else "آپ کی ایپ لائیو ہو گئی ہے اور براؤزر میں کھل گئی ہے۔", lang)
        except Exception as e:
            self.notify(str(e)[:200])
            self.say(str(e) if "Node.js" in str(e) else ("The build failed. Please check the log." if lang == "en" else "بلڈ ناکام ہو گیا۔"), lang)
        finally:
            self.state("Idle")

    def handle_text(self, text, source="voice"):
        with self.lock:
            try:
                self.state("Thinking")
                cmd = llm.route(text)
                if cmd.intent == "stop":
                    self.say(cmd.reply, cmd.language); return
                must_confirm = (
                    cmd.needs_confirmation
                    or cmd.intent == "delete_file"
                    or (cmd.intent == "power" and cmd.value.lower() in ("shutdown", "restart"))
                )
                if must_confirm:
                    q = cmd.reply or ("Should I go ahead? Yes or no." if cmd.language == "en" else "کیا میں یہ کر دوں؟ ہاں یا نہیں۔")
                    if not self.confirm(q, cmd.language):
                        self.say("Okay, cancelled." if cmd.language == "en" else "ٹھیک ہے، منسوخ۔", cmd.language)
                        return
                self.state("Executing")
                result = self.execute(cmd)
                storage.add_history(text, cmd.intent, result)
                low_res = result.lower()
                failed = bool(result) and (low_res.startswith(FAILURE_PREFIXES) or low_res.endswith("is not running"))
                if failed:
                    self.say(result, "en")
                elif cmd.intent == "chat" or not must_confirm:
                    self.say(cmd.reply or result, cmd.language)
                else:
                    self.say(result or cmd.reply, "en")
            except RuntimeError as e:
                self.say("Please add your Gemini key in settings." if "NO_API_KEY" in str(e) else "Something went wrong.")
            except Exception as e:
                print("[error]", e); self.say("Sorry, something went wrong.")
            finally:
                self.state("Idle")

    def loop(self):
        while self.running:
            try:
                audio = voice.record_utterance(
                    wait_timeout=3600,
                    on_level=self.orb.level_changed.emit,
                    on_start=lambda: self.state("Listening"),
                )
                if audio is None:
                    self.state("Idle")
                    continue
                self.state("Thinking")
                text = voice.transcribe(audio)
                if not text:
                    self.state("Idle")
                    continue
                low = text.lower()
                wake = any(w in low for w in WAKE)
                if not (wake or time.time() < self.active_until or storage.get_setting("always_listen") == "1"):
                    self.state("Idle"); continue
                self.handle_text(text)
                self.active_until = time.time() + 8
            except Exception as e:
                print("[loop]", e); self.state("Idle"); time.sleep(1)

    def poke(self):
        self.active_until = time.time() + 10
        self.state("Listening")


def main():
    app = QApplication(sys.argv)
    app.setQuitOnLastWindowClosed(False)
    if not storage.get_api_key():
        if ui.SettingsDialog().exec() == 0 and not storage.get_api_key():
            return 0
    orb = ui.Orb(); orb.show()
    asst = Assistant(orb)
    orb.clicked.connect(asst.poke)
    asst.sync.start()
    threading.Thread(target=asst.loop, daemon=True).start()
    tray = ui.make_tray(app, orb, lambda: ui.SettingsDialog(orb).exec(), app.quit)
    code = app.exec()
    asst.running = False; asst.sync.stop()
    return code


if __name__ == "__main__":
    sys.exit(main())
