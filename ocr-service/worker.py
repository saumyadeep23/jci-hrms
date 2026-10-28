"""One pre-warmed, replaceable process. The API process never imports Paddle.

Use spawn, not fork: native OCR thread pools must be initialized in the process
that actually performs inference. A timeout kills that process before replacement.
"""
import multiprocessing as mp
import os
import threading
import time
import uuid
import logging
import traceback
from dataclasses import dataclass


class PaddleEngine:
    def __init__(self):
        from paddleocr import PPStructureV3
        import paddleocr
        self.version = getattr(paddleocr, "__version__", "unknown")
        self.pipeline = PPStructureV3()

    def predict(self, path, page_start, page_end):
        # Render PDFs inside the worker, and honor the requested inclusive page range.
        if path.lower().endswith(".pdf"):
            import fitz
            import numpy as np
            with fitz.open(path) as pdf:
                first, last = (page_start or 1), (page_end or len(pdf))
                if not 1 <= first <= last <= len(pdf):
                    raise ValueError("INVALID_PAGE_RANGE")
                if last - first + 1 > int(os.getenv("OCR_MAX_PAGES", "6")):
                    raise ValueError("PAGE_LIMIT_EXCEEDED")
                pages = []
                for index in range(first - 1, last):
                    page = pdf[index]
                    # Bound decoded page size as well as compressed upload size.
                    scale = min(2.0, 2400 / max(page.rect.width, page.rect.height))
                    pix = page.get_pixmap(matrix=fitz.Matrix(scale, scale), colorspace=fitz.csRGB)
                    rgb = np.frombuffer(pix.samples, dtype=np.uint8).reshape(pix.height, pix.width, 3)
                    pages.extend(self._markdown(rgb[:, :, ::-1].copy()))
                return pages
        if (page_start not in (None, 1)) or (page_end not in (None, 1)):
            raise ValueError("INVALID_PAGE_RANGE")
        from PIL import Image
        import numpy as np
        with Image.open(path) as image:
            if image.width * image.height > 25_000_000:
                raise ValueError("IMAGE_PIXEL_LIMIT_EXCEEDED")
            image = image.convert("RGB")
            image.thumbnail((2400, 2400))
            return self._markdown(np.asarray(image)[:, :, ::-1].copy())

    def _markdown(self, image):
        texts = []
        for result in self.pipeline.predict(image):
            markdown = getattr(result, "markdown", None)
            if isinstance(markdown, dict):
                markdown = markdown.get("markdown_texts")
            if markdown:
                texts.append(str(markdown))
        return texts


def _worker_main(connection, engine_factory):
    try:
        engine = engine_factory()
        connection.send(("ready", engine.version))
        while True:
            request = connection.recv()
            if request is None:
                break
            token, path, first, last = request
            try:
                texts = engine.predict(path, first, last)
                if sum(len(t) for t in texts) > 4_000_000:
                    raise ValueError("OUTPUT_LIMIT_EXCEEDED")
                connection.send((token, "ok", texts))
            except Exception as exc:
                # Do not return exception details: parsers may embed document text/paths.
                frames = traceback.extract_tb(exc.__traceback__)
                logging.getLogger(__name__).error(
                    "OCR inference exception_type=%s frames=%s", type(exc).__name__,
                    [(os.path.basename(f.filename), f.name, f.lineno) for f in frames])
                connection.send((token, "error", []))
    except (EOFError, BrokenPipeError):
        pass
    except Exception:
        try:
            connection.send(("startup_error", "MODEL_LOAD_FAILED"))
        except (EOFError, BrokenPipeError, OSError):
            pass
    finally:
        connection.close()


@dataclass(frozen=True)
class InferenceResult:
    ok: bool
    texts: list
    reason: str | None
    version: str


class WarmWorker:
    def __init__(self, engine_factory=PaddleEngine, timeout=400, startup_timeout=300, max_requests=20):
        if min(timeout, startup_timeout, max_requests) <= 0:
            raise ValueError("Worker bounds must be positive")
        self.factory = engine_factory
        self.timeout = timeout
        self.startup_timeout = startup_timeout
        self.max_requests = max_requests
        self.context = mp.get_context("spawn")
        self.lock = threading.Lock()
        self.process = None
        self.connection = None
        self.state = "loading"
        self.version = "unknown"
        self.requests = 0
        self.closed = False
        self.last_failure = None
        self.replacement = None

    def health(self):
        process = self.process
        alive = process is not None and process.is_alive()
        status = "ok" if alive and self.state in ("ready", "busy") else self.state
        if not alive and self.state == "ready":
            status = "failed"
        return {"status": status,
                "worker_state": self.state, "worker_pid": process.pid if alive else None,
                "requests_served": self.requests, "max_requests": self.max_requests,
                "provider_version": self.version, "last_failure": self.last_failure}

    def start_background(self):
        self.replacement = threading.Thread(target=self.start, daemon=True, name="ocr-worker-loader")
        self.replacement.start()

    def start(self):
        with self.lock:
            if self.closed:
                return
            self._stop()
            self.state = "loading"
            parent, child = self.context.Pipe()
            self.connection = parent
            self.process = self.context.Process(target=_worker_main, args=(child, self.factory), daemon=True)
            try:
                self.process.start()
                child.close()
                if not parent.poll(self.startup_timeout):
                    raise TimeoutError()
                kind, version = parent.recv()
                if kind != "ready":
                    raise RuntimeError()
                if self.closed:
                    self._stop()
                    return
                self.version, self.requests, self.state = version, 0, "ready"
            except Exception:
                child.close()
                self._stop()
                self.state = "stopped" if self.closed else "failed"
                self.last_failure = "MODEL_LOAD_FAILED_OR_TIMED_OUT"

    def infer(self, path, page_start=None, page_end=None):
        if not self.lock.acquire(blocking=False):
            return InferenceResult(False, [], "OCR_BUSY_OR_LOADING", self.version)
        replace = False
        try:
            if self.closed or self.state != "ready":
                # A failed model load is retried on a subsequent request, without an unbounded loop.
                replace = not self.closed and self.state == "failed"
                if replace:
                    self.state = "restarting"
                return InferenceResult(False, [], "OCR_WORKER_NOT_READY", self.version)
            self.state = "busy"
            token = str(uuid.uuid4())
            self.connection.send((token, path, page_start, page_end))
            if not self.connection.poll(self.timeout):
                self.last_failure = "OCR_INFERENCE_TIMED_OUT"
                self._stop()
                self.state = "restarting"
                replace = True
                return InferenceResult(False, [], self.last_failure, self.version)
            received_token, kind, texts = self.connection.recv()
            if received_token != token:
                raise RuntimeError("Unexpected worker response")
            self.requests += 1
            if kind != "ok":
                self.last_failure = "OCR_INFERENCE_FAILED"
                self._stop()
                self.state, replace = "restarting", True
                return InferenceResult(False, [], self.last_failure, self.version)
            self.state = "ready"
            if self.requests >= self.max_requests:
                self.state, replace = "recycling", True
            return InferenceResult(True, texts, None, self.version)
        except (EOFError, BrokenPipeError, OSError, RuntimeError):
            self._stop()
            self.last_failure = "OCR_WORKER_EXITED"
            self.state, replace = "restarting", not self.closed
            return InferenceResult(False, [], self.last_failure, self.version)
        finally:
            self.lock.release()
            if replace and not self.closed:
                self.start_background()

    def _stop(self):
        process, connection = self.process, self.connection
        if process is not None and process.pid is not None:
            if process.is_alive():
                process.terminate()
                process.join(timeout=3)
            if process.is_alive():
                process.kill()
                process.join(timeout=2)
            if process.is_alive():
                raise RuntimeError("Worker did not terminate; replacement refused")
        if connection is not None:
            connection.close()
        self.process = self.connection = None

    def close(self):
        self.closed = True
        self._stop()
        self.state = "stopped"
