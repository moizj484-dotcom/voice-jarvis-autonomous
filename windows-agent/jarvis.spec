# PyInstaller spec -- run: pyinstaller jarvis.spec
from PyInstaller.utils.hooks import collect_all
datas, binaries, hidden = [("starter-template", "starter-template")], [], ["edge_tts", "comtypes", "pycaw", "keyring.backends.Windows", "win32ctypes.pywin32"]
for pkg in ("faster_whisper", "ctranslate2", "onnxruntime", "tokenizers", "pygame", "google.genai", "zeroconf", "sounddevice", "screen_brightness_control", "websockets", "cryptography", "pydantic", "keyring"):
    try:
        d, b, h = collect_all(pkg)
        datas += d; binaries += b; hidden += h
    except Exception:
        pass
a = Analysis(["main.py"], pathex=["."], binaries=binaries, datas=datas, hiddenimports=hidden, noarchive=False)
pyz = PYZ(a.pure)
exe = EXE(pyz, a.scripts, [], exclude_binaries=True, name="VoiceJarvis", console=False, disable_windowed_traceback=False)
coll = COLLECT(exe, a.binaries, a.datas, name="VoiceJarvis")
