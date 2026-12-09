"""Gemini wrapper with strict JSON schemas and 429 back-off."""
import time
from google import genai
from google.genai import types
from pydantic import BaseModel
from typing import Literal
from . import storage

MODEL = "gemini-2.5-flash"
_client = None
_key = None


def client():
    global _client, _key
    k = storage.get_api_key()
    if not k:
        raise RuntimeError("NO_API_KEY")
    if _client is None or k != _key:
        _client, _key = genai.Client(api_key=k), k
    return _client


def generate(prompt: str, schema=None, system: str = "", temperature: float = 0.3):
    cfg = dict(temperature=temperature, system_instruction=system or None)
    if schema is not None:
        cfg.update(response_mime_type="application/json", response_schema=schema)
    last = None
    for attempt in range(4):
        try:
            r = client().models.generate_content(model=MODEL, contents=prompt, config=types.GenerateContentConfig(**cfg))
            return r.parsed if schema is not None else (r.text or "")
        except Exception as e:  # 429 / transient
            last = e
            if "429" in str(e) or "RESOURCE_EXHAUSTED" in str(e) or "503" in str(e):
                time.sleep(15 * (attempt + 1))
                continue
            raise
    raise last


INTENTS = Literal["open_app", "close_app", "volume", "brightness", "search_files", "open_url", "web_search",
                  "power", "delete_file", "build_app", "forward_to_phone", "set_alias", "chat", "stop"]


class Command(BaseModel):
    intent: INTENTS
    target: str = ""
    value: str = ""
    reply: str
    needs_confirmation: bool = False
    language: Literal["ur", "en"] = "en"


SYSTEM = """You are Jarvis, a voice-only Windows desktop assistant. The user speaks Urdu, English, or mixed Roman Urdu/English.
Return ONE command as JSON matching the schema.
- open_app/close_app: target = app name in English (e.g. "chrome", "notepad", "whatsapp").
- volume: value = integer 0-100 for absolute, or "+10"/"-10" for relative, or "mute"/"unmute".
- brightness: value = integer 0-100, or "+10"/"-10".
- search_files: target = filename keywords.
- open_url: target = full https URL. web_search: target = query.
- power: value = one of shutdown, restart, sleep, lock. Always needs_confirmation=true for shutdown/restart.
- delete_file: target = full path or file name. Always needs_confirmation=true.
- build_app: user wants a website/web app built (e.g. "Mujhe ek Health Management System chahiye"). target = the app idea in English with every feature mentioned.
- forward_to_phone: anything about the PHONE (calls, SMS, WhatsApp, Instagram reels, wifi/bluetooth/flashlight/alarm on phone). value = the user's request rewritten as a clear English sentence. Calls/SMS/WhatsApp sends need needs_confirmation=true.
- set_alias: remember a nickname. target = nickname, value = app name or path.
- chat: just answer. stop: user says stop/cancel/band karo.
`reply` is what you will say aloud, one short sentence. If the user spoke Urdu or Roman Urdu write reply in Urdu script and language="ur"; if English write English and language="en".
If needs_confirmation is true, reply must be the confirmation question."""


def route(text: str) -> Command:
    return generate(text, schema=Command, system=SYSTEM, temperature=0.1)
