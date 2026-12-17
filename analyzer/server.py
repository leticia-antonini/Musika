"""Servidor HTTP do analisador. O Musika manda o arquivo de áudio inteiro no corpo de POST /analyze
(assim o analisador roda em qualquer computador, sem acesso à pasta das músicas) e recebe o JSON.

GET /health responde a versão, para o servidor saber se está ligado.
"""

import json
import multiprocessing
import os
import signal
import sys
import tempfile
import threading
import time
from concurrent.futures import ProcessPoolExecutor
from concurrent.futures.process import BrokenProcessPool
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

MAX_BYTES = int(os.environ.get("MAX_UPLOAD_MB", "300")) * 1024 * 1024

# A análise roda num processo filho com os modelos carregados: se o Essentia travar num arquivo
# (segfault), só aquele pedido falha e o filho é recriado. O filho nasce por "spawn" (o TensorFlow
# trava depois de um fork) e só ele importa o Essentia.
_analyzer = None


def _load():
    global _analyzer
    from analyze import Analyzer

    _analyzer = Analyzer()


def _analyze(path):
    return _analyzer.analyze(path)


def _version():
    from analyze import VERSION

    return VERSION


class Pool:
    def __init__(self):
        self.lock = threading.Lock()
        self.pool = self._new()

    def _new(self):
        pool = ProcessPoolExecutor(max_workers=1, mp_context=multiprocessing.get_context("spawn"), initializer=_load)
        self.version = pool.submit(_version).result()  # carrega os modelos já na subida
        return pool

    def analyze(self, path):
        with self.lock:
            try:
                return self.pool.submit(_analyze, path).result()
            except BrokenProcessPool:
                self.pool = self._new()
                raise ValueError("O analisador travou ao ler este arquivo.") from None


analyzer = None


class Handler(BaseHTTPRequestHandler):
    def _json(self, status, body):
        data = json.dumps(body).encode()
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def do_GET(self):
        if self.path == "/health":
            self._json(200, {"version": analyzer.version})
        else:
            self._json(404, {"error": "Não encontrado."})

    def do_POST(self):
        if self.path.split("?")[0] != "/analyze":
            return self._json(404, {"error": "Não encontrado."})
        length = int(self.headers.get("Content-Length") or 0)
        if length <= 0 or length > MAX_BYTES:
            return self._json(413 if length else 400, {"error": "Arquivo vazio ou grande demais."})
        # A extensão ajuda o ffmpeg do Essentia a reconhecer o formato.
        ext = os.path.splitext(self.headers.get("X-Filename") or "")[1][:8] or ".audio"
        with tempfile.NamedTemporaryFile(suffix=ext) as tmp:
            remaining = length
            while remaining > 0:
                chunk = self.rfile.read(min(remaining, 1 << 20))
                if not chunk:
                    break
                tmp.write(chunk)
                remaining -= len(chunk)
            tmp.flush()
            started = time.monotonic()
            try:
                result = analyzer.analyze(tmp.name)
            except Exception as error:  # arquivo corrompido, formato desconhecido
                return self._json(422, {"error": str(error) or type(error).__name__})
        result["seconds"] = round(time.monotonic() - started, 2)
        self._json(200, result)

    def log_message(self, format, *args):
        sys.stderr.write("%s %s\n" % (self.address_string(), format % args))


if __name__ == "__main__":
    # Como PID 1 no contêiner, o Python ignora o SIGTERM do `docker stop` sem isto.
    signal.signal(signal.SIGTERM, lambda *_: os._exit(0))
    analyzer = Pool()
    port = int(os.environ.get("PORT", "8000"))
    print(f"Analisador do Musika ouvindo na porta {port}", flush=True)
    ThreadingHTTPServer(("0.0.0.0", port), Handler).serve_forever()
