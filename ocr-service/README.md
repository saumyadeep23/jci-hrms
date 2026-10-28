# Medical OCR: one pre-warmed worker

Start from this directory with `docker compose up -d --build`. The service is
published only at `http://127.0.0.1:8088`. Stop with `docker compose stop`.
The existing image includes model weights; this execution redesign reuses those
layers. Health is HTTP 503 while models load, HTTP 200 once a worker is ready,
and remains responsive during inference.

## Process model

- The API process never imports Paddle or initializes its native thread pools.
- Exactly one **spawned** worker loads PP-StructureV3 once and handles requests
  sequentially. No fork-after-model-load and no per-request model construction.
- Concurrent calls fail closed with `OCR_BUSY_OR_LOADING`; they are not placed
  into an unbounded processing queue.
- At the inference deadline, the supervisor sends terminate, waits at most three
  seconds, then kills and joins the worker if necessary. Only after that does it
  spawn a fresh replacement. The failed request is not silently retried.
- A crash/inference failure also causes replacement. A worker that dies while
  idle is detected on the next request, which triggers recovery.
- After 20 completed requests, the worker is recycled. Replacement takes a model
  loading interval; requests during that time report unavailable.
- The API uses a background processing thread only to supervise the worker and
  keep health/request handling responsive. Inference itself runs in the bounded
  worker **process**, so a timeout stops the actual work.
- Temporary uploads belong to the supervision thread and are removed when work
  finishes, including failures/client disconnects. Deadlines kill the worker
  before the temporary file is removed.

## Bounds

| Environment variable | Default |
| --- | ---: |
| OCR_INFERENCE_TIMEOUT_SECONDS | 400 |
| OCR_STARTUP_TIMEOUT_SECONDS | 300 |
| OCR_MAX_REQUESTS_PER_WORKER | 20 |
| OCR_MAX_PAGES | 6 |

Uploads are bounded to 20 MiB. PDF page ranges are inclusive, validated and
processed inside the worker. PDF rendering is capped at 2,400 pixels on the long
edge, and images above 25 million decoded pixels are refused before inference.
The container memory cap remains 6 GiB. Do not run multiple Uvicorn workers:
each would create its own OCR process/model allocation.

Local Java integration is enabled by `backend/config/application.properties`
when the backend starts from `backend/`. Its 420-second per-document timeout is
above the service's 400-second inference deadline; the local total run is bounded
to 900 seconds. Those values do not promise a particular extraction latency.

## Verification, 26 October 2026

Seven network-isolated supervisor tests passed using real spawned OS processes
and a synthetic engine. They cover reuse/large pipe output, request-budget
rotation, simultaneous request rejection, responsive health, crashes, idle
process death, model-load failure and timeout recovery. The timeout test uses a
worker that ignores SIGTERM on Linux and verifies that it is dead before a
replacement serves the next request.

Run tests without loading any model:

    python -m unittest discover -s tests -v

A live PP-StructureV3 test processed the synthetic pharmacy invoice twice:

| Run | Seconds | Lines | Header total | Worker PID |
| --- | ---: | ---: | ---: | ---: |
| First | 18.01 | 3 | 185.00 | 13 |
| Second | 9.55 | 3 | 185.00 | 13 |

Both yielded line amounts 60.00, 80.00 and 45.00, matching the synthetic ground
truth. Health responded in 0.002 seconds while processing. Container memory
observed after processing was about 3.53 GiB; this is an observation, not a
load-tested maximum. `tests/live_smoke.py` provides the opt-in real-service test.
Measured results are saved under `tmp/ocr-warm-worker-smoke.json`.

These checks establish the execution redesign and printed synthetic-invoice
extraction. They do not establish handwritten-prescription accuracy, complete
patient/doctor/medicine/test extraction, real-world table-parser coverage, or
an authenticated upload-to-submitted-claim walkthrough. The existing parser's
limitations remain. No real medical documents were used in these tests.

### PDF upload failure corrected (26 October 2026)

The execution redesign introduced an explicit `import fitz` for PDF rendering,
but the image did not install PyMuPDF. Real PDF requests therefore raised
`ModuleNotFoundError` before recognition. Their subsequent requests encountered
the replacement worker loading. Earlier PNG-only live checks missed this gap.
The Dockerfile now installs PyMuPDF 1.26.5 and checks its import at build time.
`tests/test_pdf_rendering.py` covers actual PDF page rendering and page-range
validation without loading models; eight service tests pass in total.

The rebuilt service successfully processed a synthetic PDF invoice in 55.95
seconds, then again in 40.22 seconds using the same worker, returning three lines
(60, 80, 45) and total INR 185 each time. Results: `tmp/ocr-pdf-smoke.json`. This checks the
previously failing PDF execution path, not real prescription recognition.
Safe diagnostics log exception class and code locations, never exception messages
or medical text. Application unavailable messages no longer imply configuration
is missing for every processing failure.
