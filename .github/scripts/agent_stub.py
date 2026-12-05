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
import os
import sys
import time
import wave
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

LOG = os.environ.get("EDJO_STUB_LOG", "/tmp/agent-stub.log")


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
FILLER = tiny_wav_b64(0.6)
CLIP = tiny_wav_b64(2.0)
NO_STREAM = False


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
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

    def _stream_reply(self) -> None:
        """Newline-delimited JSON, flushed line by line, the way the real agent streams."""
        self.send_response(200)
        self.send_header("Content-Type", "application/x-ndjson")
        self.send_header("Transfer-Encoding", "chunked")
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        start = time.monotonic()

        def emit(obj: dict) -> None:
            obj["ms"] = int((time.monotonic() - start) * 1000)
            data = (json.dumps(obj, ensure_ascii=False) + "\n").encode()
            self.wfile.write(b"%x\r\n" % len(data) + data + b"\r\n")
            self.wfile.flush()
            log(f"  stream {obj.get('type')} ms={obj['ms']} bytes={len(data)}")

        schedule = [
            (0.0, {"type": "filler", "audioBase64": FILLER}),
            (0.2, {"type": "transcript", "text": "(صوت من التطبيق)"}),
            (0.8, {"type": "sentence", "text": "أهلاً يا ميدو.", "audioBase64": CLIP}),
            (1.8, {"type": "sentence", "text": "أنا إدجو وجاهز أساعدك.", "audioBase64": CLIP}),
            (2.6, {"type": "done", "replyText": "أهلاً يا ميدو. أنا إدجو وجاهز أساعدك.", "endCall": False}),
        ]
        for at, obj in schedule:
            wait = at - (time.monotonic() - start)
            if wait > 0:
                time.sleep(wait)
            emit(obj)
        self.wfile.write(b"0\r\n\r\n")
        self.wfile.flush()

    def do_POST(self) -> None:  # noqa: N802
        length = int(self.headers.get("Content-Length") or 0)
        raw = self.rfile.read(length) if length else b""
        auth = self.headers.get("Authorization", "")
        log(f"POST {self.path} bytes={length} auth={auth[:12]}")
        if self.path.startswith("/companion/voice-stream"):
            if NO_STREAM:
                log("  stream disabled on this stub: answering 404")
                self._send(404, {"ok": False, "error": "not found"})
                return
            if raw:
                try:
                    data = json.loads(raw)
                except json.JSONDecodeError:
                    data = {}
                if "audioBase64" in data:
                    log(f"  stream audio mime={data.get('mimeType')} decoded={len(base64.b64decode(data['audioBase64']))}B")
                else:
                    log(f"  stream text={str(data.get('text', ''))[:80]}")
            self._stream_reply()
            return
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
    global NO_STREAM
    args = [a for a in sys.argv[1:]]
    if "--no-stream" in args:
        NO_STREAM = True
        args.remove("--no-stream")
    port = int(args[0]) if args else 8787
    open(LOG, "w", encoding="utf-8").close()
    log(f"stub listening on {port}")
    log(f"reply wav bytes={len(base64.b64decode(WAV))} md5={hashlib.md5(base64.b64decode(WAV)).hexdigest()}")
    ThreadingHTTPServer(("0.0.0.0", port), Handler).serve_forever()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
