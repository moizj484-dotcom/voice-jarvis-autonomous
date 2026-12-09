"""Local-only storage: SQLite + Fernet. The Fernet key lives in Windows Credential Manager."""
from contextlib import contextmanager
import os, sqlite3, secrets, time
from pathlib import Path
import keyring
from cryptography.fernet import Fernet

APP = "VoiceJarvis"
DATA_DIR = Path(os.environ.get("APPDATA", str(Path.home()))) / APP
DATA_DIR.mkdir(parents=True, exist_ok=True)
DB_PATH = DATA_DIR / "jarvis.db"
_DB_READY = False


def _fernet() -> Fernet:
    key = keyring.get_password(APP, "fernet-key")
    if not key:
        key = Fernet.generate_key().decode()
        keyring.set_password(APP, "fernet-key", key)
    return Fernet(key.encode())


@contextmanager
def _db():
    global _DB_READY
    con = sqlite3.connect(DB_PATH, timeout=15)
    try:
        if not _DB_READY:
            con.execute("CREATE TABLE IF NOT EXISTS settings(k TEXT PRIMARY KEY, v TEXT NOT NULL)")
            con.execute("CREATE TABLE IF NOT EXISTS history(id INTEGER PRIMARY KEY AUTOINCREMENT, ts REAL, heard TEXT, intent TEXT, result TEXT)")
            con.execute("CREATE TABLE IF NOT EXISTS aliases(name TEXT PRIMARY KEY, kind TEXT, value TEXT)")
            _DB_READY = True
        with con:
            yield con
    finally:
        con.close()


def set_setting(k: str, v: str) -> None:
    with _db() as con:
        con.execute("INSERT INTO settings(k,v) VALUES(?,?) ON CONFLICT(k) DO UPDATE SET v=excluded.v", (k, v))


def get_setting(k: str, default: str = "") -> str:
    with _db() as con:
        row = con.execute("SELECT v FROM settings WHERE k=?", (k,)).fetchone()
    return row[0] if row else default


def set_api_key(key: str) -> None:
    set_setting("gemini_key_enc", _fernet().encrypt(key.strip().encode()).decode())


def get_api_key() -> str:
    enc = get_setting("gemini_key_enc")
    if not enc:
        return ""
    try:
        return _fernet().decrypt(enc.encode()).decode()
    except Exception:
        return ""


def pairing_token() -> str:
    t = get_setting("pair_token")
    if not t:
        t = secrets.token_hex(3).upper()  # 6 chars, shown in Settings, typed once on the phone
        set_setting("pair_token", t)
    return t


def add_history(heard: str, intent: str, result: str) -> None:
    with _db() as con:
        con.execute("INSERT INTO history(ts,heard,intent,result) VALUES(?,?,?,?)", (time.time(), heard, intent, result))


def set_alias(name: str, kind: str, value: str) -> None:
    with _db() as con:
        con.execute("INSERT INTO aliases(name,kind,value) VALUES(?,?,?) ON CONFLICT(name) DO UPDATE SET kind=excluded.kind,value=excluded.value",
                    (name.lower(), kind, value))


def get_alias(name: str):
    with _db() as con:
        row = con.execute("SELECT kind,value FROM aliases WHERE name=?", (name.lower(),)).fetchone()
    return row
