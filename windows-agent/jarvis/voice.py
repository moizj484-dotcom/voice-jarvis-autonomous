"""STT (faster-whisper) and TTS (edge-tts) for Urdu/English."""
import asyncio, os, tempfile, time, collections, re
import numpy as np
import sounddevice as sd

SR = 16000
_model = None
_mixer_ready = False
URDU_VOICE = "ur-PK-AsadNeural"
EN_VOICE = "en-US-ChristopherNeural"


def _whisper():
    global _model
    if _model is None:
        from faster_whisper import WhisperModel
        _model = WhisperModel("small", device="cpu", compute_type="int8")
    return _model


def record_utterance(max_seconds=15.0, silence=0.9, threshold=0.012, wait_timeout=None, on_level=None):
    """Block until the user speaks and then stops. Returns float32 mono audio or None on timeout."""
    block = int(SR * 0.05)
    pre = collections.deque(maxlen=8)
    frames, started = [], False
    t0 = last_voice = time.time()
    with sd.InputStream(samplerate=SR, channels=1, dtype="float32", blocksize=block) as s:
        while True:
            data, _ = s.read(block)
            rms = float(np.sqrt(np.mean(np.square(data))))
            if on_level:
                on_level(rms)
            now = time.time()
            if rms > threshold:
                if not started:
                    frames.extend(pre)
                started, last_voice = True, now
            if started:
                frames.append(data.copy())
                if now - last_voice > silence or now - last_voice > max_seconds:
                    break
                if len(frames) * 0.05 > max_seconds:
                    break
            else:
                pre.append(data.copy())
                if wait_timeout is not None and now - t0 > wait_timeout:
                    return None
    audio = np.concatenate(frames).flatten()
    return audio if len(audio) > SR * 0.3 else None


def transcribe(audio) -> str:
    segs, _info = _whisper().transcribe(
        audio, beam_size=1, vad_filter=True,
        initial_prompt="Jarvis, WhatsApp, Instagram, Chrome, کھولو, بند کرو, haan, nahi, reel, call")
    return " ".join(s.text.strip() for s in segs).strip()


def has_urdu_script(text: str) -> bool:
    return bool(re.search(r"[\u0600-\u06FF]", text))


def speak(text: str, lang: str = "en") -> None:
    global _mixer_ready
    if not text:
        return
    import edge_tts, pygame
    if not _mixer_ready:
        pygame.mixer.init()
        _mixer_ready = True
    voice = URDU_VOICE if (lang == "ur" or has_urdu_script(text)) else EN_VOICE
    fd, path = tempfile.mkstemp(suffix=".mp3")
    os.close(fd)
    try:
        asyncio.run(edge_tts.Communicate(text, voice).save(path))
        pygame.mixer.music.load(path)
        pygame.mixer.music.play()
        while pygame.mixer.music.get_busy():
            time.sleep(0.05)
        pygame.mixer.music.unload()
    finally:
        try:
            os.remove(path)
        except OSError:
            pass


YES = ("haan", "han", "yes", "yeah", "yep", "ji", "ok", "okay", "theek", "kar do", "kardo", "sure", "ہاں", "جی", "ٹھیک", "کر دو")
NO = ("nahi", "nahin", "no", "nope", "cancel", "mat", "نہیں", "نا", "مت")


def is_yes(text: str) -> bool:
    t = text.lower()
    if any(n in t for n in NO):
        return False
    return any(y in t for y in YES)
