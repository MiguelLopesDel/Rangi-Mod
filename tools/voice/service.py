#!/usr/bin/env python3
"""Bounded loopback-only speech recognition; audio is never stored on disk."""
import argparse
import base64
import io
import json
import os
from pathlib import Path
import threading
import time
import wave
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

MAX_BODY = 1048576


def decode_audio(body):
    if len(body) > MAX_BODY:
        raise ValueError("request too large")
    payload = json.loads(body)
    audio = base64.b64decode(payload["audio"], validate=True)
    with wave.open(io.BytesIO(audio), "rb") as wav:
        if (wav.getnchannels(), wav.getsampwidth(), wav.getframerate(), wav.getcomptype()) != (1, 2, 16000, "NONE"):
            raise ValueError("expected mono PCM16 at 16 kHz")
        if not 3200 <= wav.getnframes() <= 128000:
            raise ValueError("expected 0.2 to 8 seconds")
        if len(wav.readframes(wav.getnframes())) != wav.getnframes() * 2:
            raise ValueError("truncated audio")
    return audio


def serve(backends, port, default_engine, model="", device="cpu"):
    gate = threading.BoundedSemaphore(1)

    class Handler(BaseHTTPRequestHandler):
        def setup(self):
            super().setup()
            self.connection.settimeout(10)

        def log_message(self, *_args):
            pass

        def respond(self, code, data):
            raw = json.dumps(data, ensure_ascii=False).encode()
            self.send_response(code)
            self.send_header("Content-Type", "application/json; charset=utf-8")
            self.send_header("Content-Length", str(len(raw)))
            self.end_headers()
            self.wfile.write(raw)

        def do_GET(self):
            self.respond(200 if self.path == "/health" else 404, {"ready": self.path == "/health", "engine": default_engine, "model": model, "device": device})

        def do_POST(self):
            # Browsers cannot submit recordings through a cross-origin HTML form.
            if (self.path != "/transcribe" or self.headers.get("Origin")
                    or self.headers.get_content_type() != "application/json"):
                self.respond(403, {"error": "unsupported request"})
                return
            if not gate.acquire(blocking=False):
                self.respond(429, {"error": "busy"})
                return
            try:
                length = int(self.headers.get("Content-Length", "0"))
                if not 0 < length <= MAX_BODY:
                    raise ValueError("invalid length")
                raw = self.rfile.read(length)
                audio = decode_audio(raw)
                vocabulary = json.loads(raw).get("vocabulary", "")
                if not isinstance(vocabulary, str) or len(vocabulary) > 1200:
                    raise ValueError("invalid vocabulary")
                engine = json.loads(raw).get("engine", default_engine)
                if engine not in backends:
                    self.respond(409, {"error": "engine unavailable"})
                    return
                grammar = json.loads(raw).get("grammar", {})
                start = time.monotonic()
                out = backends[engine].recognize(audio, grammar if engine == "vosk" else vocabulary)
                out["model"] = model if engine == "whisper" else "small-pt"
                out["device"] = getattr(backends[engine], "device", "cpu")
                out["fallback_available"] = engine == "vosk" and "whisper" in backends
                out["inference_ms"] = round((time.monotonic() - start) * 1000, 1)
                self.respond(200, out)
            except (ValueError, KeyError, TypeError, wave.Error):
                self.respond(400, {"error": "invalid audio"})
            except Exception as error:
                self.respond(503, {"error": "recognizer failed", "exception": type(error).__name__, "detail": str(error)[:512]})
            finally:
                gate.release()

    class Server(ThreadingHTTPServer):
        daemon_threads = True
        request_queue_size = 2
        slots = threading.BoundedSemaphore(4)

        def process_request(self, request, client_address):
            if not self.slots.acquire(blocking=False):
                self.shutdown_request(request)
                return
            try:
                super().process_request(request, client_address)
            except Exception:
                self.slots.release()
                raise

        def process_request_thread(self, request, client_address):
            try:
                super().process_request_thread(request, client_address)
            finally:
                self.slots.release()

    with Server(("127.0.0.1", port), Handler) as server:
        print(f"Reconhecedor pronto em http://127.0.0.1:{port} (Ctrl+C encerra)", flush=True)
        try:
            server.serve_forever(poll_interval=0.5)
        except KeyboardInterrupt:
            pass


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--engine", choices=("vosk", "whisper", "hybrid"), default="vosk")
    parser.add_argument("--model", choices=("tiny", "base", "small", "medium", "large-v3", "turbo"), default="small")
    parser.add_argument("--device", choices=("auto", "cpu", "cuda"), default="cpu")
    parser.add_argument("--beam-size", type=int, choices=(1, 3, 5), default=3)
    parser.add_argument("--hints", choices=("none", "prompt", "hotwords"), default="none",
                        help="Como os nomes dos comandos são sugeridos ao Whisper (dicas demais o fazem ouvir comandos não ditos)")
    parser.add_argument("--threads", type=int, default=2)
    parser.add_argument("--port", type=int, default=17863)
    parser.add_argument("--download", action="store_true", help="Permitir baixar o modelo uma vez")
    parser.add_argument("--prepare", action="store_true", help="Baixar e preparar sem abrir o serviço")
    parser.add_argument("--cache", default=os.path.join(os.path.dirname(__file__), ".runtime", "models"))
    args = parser.parse_args()
    if not 1 <= args.threads <= 8 or not 1024 <= args.port <= 65535:
        parser.error("threads: 1–8; port: 1024–65535")
    for name in ("OMP_NUM_THREADS", "OPENBLAS_NUM_THREADS", "MKL_NUM_THREADS"):
        os.environ[name] = str(args.threads)
    from recognizers import VoskBackend, WhisperBackend
    cache = Path(args.cache)
    backends = {}
    if args.engine in ("vosk", "hybrid"):
        path = cache / "vosk-model-small-pt-0.3"
        if not (path / "final.mdl").exists():
            if not args.download:
                parser.error("Modelo de comandos ausente; execute setup.sh primeiro")
            download_vosk(cache)
        backends["vosk"] = VoskBackend(path)
    if args.engine in ("whisper", "hybrid"):
        backends["whisper"] = WhisperBackend(args.model, cache, args.threads, args.download, args.beam_size, args.device, args.hints)
    if not args.prepare:
        serve(backends, args.port, "whisper" if args.engine == "whisper" else "vosk", args.model if "whisper" in backends else "small-pt", backends["whisper"].device if "whisper" in backends else "cpu")


def download_vosk(cache, progress=None):
    import hashlib
    import urllib.request
    import zipfile
    cache.mkdir(parents=True, exist_ok=True)
    target = cache / "vosk-pt.zip"
    url = "https://huggingface.co/localstack/vosk-models/resolve/a0cabdd6801bd201c783afcc096208cde59fa182/vosk-model-small-pt-0.3.zip"
    with urllib.request.urlopen(url, timeout=60) as response, target.open("wb") as output:
        size = int(response.headers.get("Content-Length") or 0)
        got = 0
        while data := response.read(1024 * 1024):
            output.write(data)
            got += len(data)
            if progress:
                progress(got, size)
    if hashlib.sha256(target.read_bytes()).hexdigest() != "6e1ce909032e1afa7a88e68a3d628ecafff302bdf195befab308826c395e93b7":
        raise ValueError("Model checksum mismatch")
    with zipfile.ZipFile(target) as archive:
        for entry in archive.infolist():
            if not (cache / entry.filename).resolve().is_relative_to(cache.resolve()):
                raise ValueError("Invalid model archive")
        archive.extractall(cache)


if __name__ == "__main__":
    main()
