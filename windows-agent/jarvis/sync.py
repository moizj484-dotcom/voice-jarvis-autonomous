"""Local Wi-Fi sync: WebSocket server + mDNS advertisement. The phone discovers and connects to the PC."""
import asyncio, json, socket, threading, secrets
import websockets
from zeroconf import Zeroconf, ServiceInfo

SERVICE = "_jarvis._tcp.local."


def local_ip() -> str:
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    try:
        s.connect(("10.255.255.255", 1))
        return s.getsockname()[0]
    except Exception:
        return "127.0.0.1"
    finally:
        s.close()


class SyncServer:
    def __init__(self, token: str, on_command, port: int = 8765):
        self.token, self.on_command, self.port = token, on_command, port
        self.clients = set()
        self.loop = None
        self.zc = None

    def start(self):
        ip = local_ip()
        self.zc = Zeroconf()
        info = ServiceInfo(SERVICE, f"Jarvis-{socket.gethostname()}.{SERVICE}",
                           addresses=[socket.inet_aton(ip)], port=self.port, properties={"v": "1"})
        self.zc.register_service(info)
        self._info = info
        threading.Thread(target=self._run, daemon=True).start()

    def stop(self):
        try:
            self.zc.unregister_service(self._info)
            self.zc.close()
        except Exception:
            pass

    def _run(self):
        self.loop = asyncio.new_event_loop()
        asyncio.set_event_loop(self.loop)
        self.loop.run_until_complete(self._serve())

    async def _serve(self):
        async with websockets.serve(self._handler, "0.0.0.0", self.port):
            await asyncio.Future()

    async def _handler(self, ws):
        try:
            hello = json.loads(await asyncio.wait_for(ws.recv(), timeout=10))
            if hello.get("type") != "hello" or not secrets.compare_digest(str(hello.get("token", "")).upper(), self.token.upper()):
                await ws.send(json.dumps({"type": "error", "message": "bad token"}))
                await ws.close()
                return
            await ws.send(json.dumps({"type": "ok", "name": socket.gethostname()}))
            self.clients.add(ws)
            async for raw in ws:
                msg = json.loads(raw)
                if msg.get("type") == "command" and msg.get("text"):
                    threading.Thread(target=self.on_command, args=(msg["text"], "phone"), daemon=True).start()
        except Exception:
            pass
        finally:
            self.clients.discard(ws)

    def send_to_phone(self, text: str) -> bool:
        if not self.clients or not self.loop:
            return False
        payload = json.dumps({"type": "command", "text": text})

        async def _b():
            await asyncio.gather(*[c.send(payload) for c in list(self.clients)], return_exceptions=True)
        asyncio.run_coroutine_threadsafe(_b(), self.loop)
        return True
