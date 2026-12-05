#!/usr/bin/env python3
"""A minimal stand-in for the Edjo agent's companion server, used only by CI.

It implements the endpoints the Android app calls during a voice call, logs every
request with its size, and answers with a short Arabic reply plus a tiny WAV so the
app has something to play. It is NOT the real agent.

Usage: agent_stub.py [port]
"""
import base64
import hashlib
import io
import json
import struct
import sys
import wave
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

LOG = "/tmp/agent-stub.log"


def log(line: str) -> None:
    with open(LOG, "a", encoding="utf-8") as fh:
        fh.write(line + "\n")


def tiny_wav_b64(seconds: float = 15.0) -> str:
    """A tone long enough that CI can catch the app playing it.

    The app writes the received bytes to its cache dir and plays them with
    MediaPlayer, deleting the file when playback ends, so the reply has to last
    long enough for a dumpsys and a copy of the file to happen mid-playback.
    """
    buf = io.BytesIO()
    with wave.open(buf, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(16000)
        total = int(16000 * seconds)
        frames = b"".join(struct.pack("<h", int(2000 * ((i // 40) % 2 * 2 - 1))) for i in range(total))
        w.writeframes(frames)
    return base64.b64encode(buf.getvalue()).decode()


WAV = tiny_wav_b64()


class Handler(BaseHTTPRequestHandler):
    def _send(self, code: int, payload: dict) -> None:
        body = json.dumps(payload).encode()
        self.send_response(code)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self) -> None:  # noqa: N802
        log(f"GET {self.path}")
        if self.path.startswith("/health"):
            self._send(200, {"ok": True, "agent": "stub"})
        elif self.path.startswith("/companion/status"):
            self._send(200, {"activeVoice": "abdullah", "events": [], "publicUrl": "", "localUrl": ""})
        elif self.path.startswith("/companion/voices"):
            self._send(200, {"activeVoice": "abdullah", "voices": []})
        else:
            self._send(404, {"ok": False, "error": "not found"})

    def do_POST(self) -> None:  # noqa: N802
        length = int(self.headers.get("Content-Length") or 0)
        raw = self.rfile.read(length) if length else b""
        auth = self.headers.get("Authorization", "")
        log(f"POST {self.path} bytes={length} auth={auth[:12]}")
        if self.path.startswith("/companion/voice"):
            try:
                data = json.loads(raw or b"{}")
            except json.JSONDecodeError:
                data = {}
            if "audioBase64" in data:
                log(f"  audio mime={data.get('mimeType')} decoded={len(base64.b64decode(data['audioBase64']))}B")
                reply = "أهلاً يا ميدو، أنا إدجو، سمعت رسالتك الصوتية وجاهز أساعدك."
                transcript = "(صوت من التطبيق)"
            else:
                log(f"  text={data.get('text', '')[:80]}")
                reply = "تمام يا ميدو، نفذت طلبك."
                transcript = data.get("text", "")
            self._send(200, {
                "ok": True,
                "transcript": transcript,
                "replyText": reply,
                "audioBase64": WAV,
                "endCall": False,
            })
            return
        if self.path.startswith("/companion/ack"):
            self._send(200, {"ok": True})
            return
        self._send(404, {"ok": False, "error": "not found"})

    def log_message(self, fmt, *args):  # keep the runner output quiet
        log("http: " + (fmt % args))


def main() -> int:
    port = int(sys.argv[1]) if len(sys.argv) > 1 else 8787
    open(LOG, "w", encoding="utf-8").close()
    log(f"stub listening on {port}")
    log(f"reply wav bytes={len(base64.b64decode(WAV))} md5={hashlib.md5(base64.b64decode(WAV)).hexdigest()}")
    ThreadingHTTPServer(("0.0.0.0", port), Handler).serve_forever()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
