import os
import signal
import sys
import threading
import time
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from worker import WarmWorker


class FakeEngine:
    def __init__(self):
        self.version = "synthetic-test-only"

    def predict(self, path, first, last):
        if path == "hang":
            if os.name != "nt":
                signal.signal(signal.SIGTERM, signal.SIG_IGN)
            time.sleep(30)
        if path == "slow":
            time.sleep(0.4)
        if path == "crash":
            os._exit(3)
        if path == "error":
            raise ValueError("sensitive detail must not escape")
        return [f"{os.getpid()}:{first}:{last}", "x" * 100_000 if path == "large" else path]


class FailedEngine:
    def __init__(self):
        raise RuntimeError("Sensitive model path")


class WorkerTests(unittest.TestCase):
    def make(self, **kwargs):
        worker = WarmWorker(FakeEngine, startup_timeout=10, **kwargs)
        worker.start()
        self.addCleanup(worker.close)
        self.assertEqual(worker.health()["status"], "ok")
        return worker

    def wait_ready(self, worker, old_pid):
        deadline = time.monotonic() + 12
        while time.monotonic() < deadline:
            health = worker.health()
            if health["status"] == "ok" and health["worker_pid"] != old_pid:
                return health["worker_pid"]
            time.sleep(0.02)
        self.fail("Replacement never became ready")

    def test_same_loaded_worker_serves_multiple_requests_and_large_output(self):
        worker = self.make()
        first_pid = worker.health()["worker_pid"]
        for path in ("invoice", "large", "prescription"):
            result = worker.infer(path, 2, 3)
            self.assertTrue(result.ok)
            self.assertEqual(result.texts[0], f"{first_pid}:2:3")
        self.assertEqual(worker.health()["requests_served"], 3)
        self.assertEqual(worker.health()["worker_pid"], first_pid)

    def test_request_budget_recycles_worker_after_returning_result(self):
        worker = self.make(max_requests=2)
        old_pid = worker.health()["worker_pid"]
        self.assertTrue(worker.infer("one").ok)
        self.assertTrue(worker.infer("two").ok)
        self.wait_ready(worker, old_pid)
        self.assertTrue(worker.infer("three").ok)

    def test_timeout_kills_uncooperative_worker_and_replacement_handles_next_request(self):
        worker = self.make(timeout=0.2)
        old_process = worker.process
        result = worker.infer("hang")
        self.assertFalse(result.ok)
        self.assertEqual(result.reason, "OCR_INFERENCE_TIMED_OUT")
        self.assertFalse(old_process.is_alive())
        self.wait_ready(worker, old_process.pid)
        self.assertTrue(worker.infer("recovered").ok)

    def test_busy_rejects_second_request_without_blocking_health(self):
        worker = self.make()
        result = []
        request = threading.Thread(target=lambda: result.append(worker.infer("slow")))
        request.start()
        deadline = time.monotonic() + 2
        while worker.state != "busy" and time.monotonic() < deadline:
            time.sleep(0.01)
        start = time.monotonic()
        self.assertEqual(worker.health()["status"], "ok")
        self.assertEqual(worker.infer("second").reason, "OCR_BUSY_OR_LOADING")
        self.assertLess(time.monotonic() - start, 0.1)
        request.join(timeout=2)
        self.assertTrue(result[0].ok)

    def test_crash_restarts_worker(self):
        worker = self.make()
        old_pid = worker.health()["worker_pid"]
        self.assertEqual(worker.infer("crash").reason, "OCR_WORKER_EXITED")
        self.wait_ready(worker, old_pid)
        self.assertTrue(worker.infer("after-crash").ok)

    def test_idle_worker_death_is_detected_and_next_request_triggers_recovery(self):
        worker = self.make()
        old = worker.process
        old.kill()
        old.join(timeout=2)
        self.assertEqual(worker.health()["status"], "failed")
        self.assertFalse(worker.infer("detect-crash").ok)
        self.wait_ready(worker, old.pid)
        self.assertTrue(worker.infer("recovered").ok)

    def test_failed_model_load_is_unavailable_and_closes_cleanly(self):
        worker = WarmWorker(FailedEngine, startup_timeout=5)
        self.addCleanup(worker.close)
        worker.start()
        self.assertEqual(worker.health()["status"], "failed")
        self.assertEqual(worker.last_failure, "MODEL_LOAD_FAILED_OR_TIMED_OUT")


if __name__ == "__main__":
    unittest.main()
