"""Windows OS-control tools. No hard-coded user paths."""
import os, re, subprocess, shutil, webbrowser, ctypes
from pathlib import Path
import psutil

HOME = Path(os.path.expanduser("~"))
START_MENU_DIRS = [
    Path(os.environ.get("ProgramData", r"C:\ProgramData")) / "Microsoft/Windows/Start Menu/Programs",
    Path(os.environ.get("APPDATA", str(HOME))) / "Microsoft/Windows/Start Menu/Programs",
]
KNOWN = {"chrome": "chrome", "google chrome": "chrome", "edge": "msedge", "firefox": "firefox", "notepad": "notepad",
         "calculator": "calc", "paint": "mspaint", "explorer": "explorer", "file explorer": "explorer",
         "cmd": "cmd", "terminal": "wt", "word": "winword", "excel": "excel", "powerpoint": "powerpnt",
         "vscode": "code", "vs code": "code", "settings": "ms-settings:", "task manager": "taskmgr"}


def _norm(s: str) -> str:
    return re.sub(r"[^a-z0-9]", "", s.lower())


def _find_shortcut(name: str):
    n = _norm(name)
    best = None
    for base in START_MENU_DIRS:
        if not base.exists():
            continue
        for p in base.rglob("*.lnk"):
            pn = _norm(p.stem)
            if pn == n:
                return p
            if n in pn and (best is None or len(pn) < len(_norm(best.stem))):
                best = p
    return best


def open_app(name: str) -> str:
    from . import storage
    alias = storage.get_alias(name)
    if alias:
        name = alias[1]
    key = name.lower().strip()
    target = KNOWN.get(key, key)
    if target.endswith(":"):
        os.startfile(target)
        return f"Opened {name}"
    exe = shutil.which(target)
    if exe:
        subprocess.Popen([exe], close_fds=True)
        return f"Opened {name}"
    lnk = _find_shortcut(name)
    if lnk:
        os.startfile(str(lnk))
        return f"Opened {name}"
    try:  # App Paths registry / Windows "start" resolution
        r = subprocess.run(
            ["cmd", "/c", "start", "", target],
            capture_output=True,
            timeout=8,
            creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0),
        )
        if r.returncode == 0:
            return f"Opened {name}"
    except Exception:
        pass
    return f"I could not find {name}"


def close_app(name: str) -> str:
    n = _norm(KNOWN.get(name.lower().strip(), name))
    killed = 0
    for p in psutil.process_iter(["name"]):
        pn = _norm(os.path.splitext(p.info["name"] or "")[0])
        if pn and (pn == n or n in pn):
            try:
                p.terminate()
                killed += 1
            except Exception:
                pass
    return f"Closed {name}" if killed else f"{name} is not running"


def _parse_level(value: str, cur: float) -> int:
    v = (value or "").strip().lower().replace("%", "").strip()
    if not v:
        raise ValueError("empty")
    if v in ("up", "increase", "louder", "brighter"):
        return max(0, min(100, int(round(cur + 10))))
    if v in ("down", "decrease", "quieter", "dimmer"):
        return max(0, min(100, int(round(cur - 10))))
    if v in ("max", "full"):
        return 100
    if v in ("min", "zero"):
        return 0
    delta = int(float(v))
    target = (cur + delta) if v[0] in "+-" else delta
    return max(0, min(100, int(round(target))))


def set_volume(value: str) -> str:
    import comtypes
    from pycaw.pycaw import AudioUtilities, IAudioEndpointVolume

    comtypes.CoInitialize()
    try:
        speakers = AudioUtilities.GetSpeakers()
        vol = getattr(speakers, "EndpointVolume", None)
        if vol is None:
            iface = speakers.Activate(IAudioEndpointVolume._iid_, comtypes.CLSCTX_ALL, None)
            vol = ctypes.cast(iface, ctypes.POINTER(IAudioEndpointVolume))
        v = (value or "").strip().lower()
        if v in ("mute", "unmute"):
            vol.SetMute(1 if v == "mute" else 0, None)
            return v.capitalize() + "d"
        cur = vol.GetMasterVolumeLevelScalar() * 100
        try:
            target = _parse_level(v, cur)
        except Exception:
            return "Invalid volume value"
        vol.SetMasterVolumeLevelScalar(target / 100.0, None)
        return f"Volume {target} percent"
    finally:
        comtypes.CoUninitialize()


def set_brightness(value: str) -> str:
    import screen_brightness_control as sbc

    try:
        vals = sbc.get_brightness()
        cur = vals[0] if isinstance(vals, list) and vals else int(vals)
        target = _parse_level(value, cur)
        sbc.set_brightness(target)
        return f"Brightness {target} percent"
    except ValueError:
        return "Invalid brightness value"
    except Exception:
        return "Brightness control is not supported on this display"


def search_files(query: str, limit=5):
    words = [w for w in re.split(r"\s+", query.lower()) if w]
    hits = []
    roots = [HOME / d for d in ("Desktop", "Documents", "Downloads", "Pictures", "Videos", "Music")]
    for root in roots:
        if not root.exists():
            continue
        for dp, dn, fn in os.walk(root):
            dn[:] = [d for d in dn if not d.startswith(".") and d != "node_modules"]
            for f in fn:
                if all(w in f.lower() for w in words):
                    hits.append(os.path.join(dp, f))
                    if len(hits) >= limit:
                        return hits
    return hits


def open_url(url: str) -> str:
    if not re.match(r"^https?://", url):
        url = "https://" + url
    webbrowser.open(url)
    return "Opened link"


def web_search(q: str) -> str:
    from urllib.parse import quote_plus
    webbrowser.open("https://www.google.com/search?q=" + quote_plus(q))
    return "Searching"


def power(action: str) -> str:
    a = action.lower()
    if a == "shutdown":
        subprocess.Popen(["shutdown", "/s", "/t", "5"])
    elif a == "restart":
        subprocess.Popen(["shutdown", "/r", "/t", "5"])
    elif a == "sleep":
        subprocess.Popen(["rundll32.exe", "powrprof.dll,SetSuspendState", "0,1,0"])
    elif a == "lock":
        ctypes.windll.user32.LockWorkStation()
    else:
        return "Unknown power action"
    return a.capitalize()


def delete_file(target: str) -> str:
    from send2trash import send2trash
    p = Path(target)
    if not p.exists():
        found = search_files(target, 1)
        if not found:
            return "File not found"
        p = Path(found[0])
    send2trash(str(p))  # recycle bin, so it is recoverable
    return f"Moved {p.name} to Recycle Bin"
