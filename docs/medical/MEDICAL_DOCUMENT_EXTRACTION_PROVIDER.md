# Medical document extraction provider seam

Recorded: 24 October 2026, as part of MED-2 (see MEDICAL_WORKSPACE_IMPLEMENTATION_PLAN.md).

## What exists today

`MedicalDocumentExtractionProvider` (backend/src/main/java/in/gov/jci/hrms/service) is the only
seam for OCR/document-AI extraction of uploaded medical claim evidence. The only implementation
shipped is `UnavailableMedicalDocumentExtractionProvider`, which always returns
`ExtractionResult.unavailable("EXTRACTION_PROVIDER_UNAVAILABLE")` - it never fabricates a provider
name, date, invoice number, amount, or confidence score. Every `MedicalClaimDocument` uploaded
through the Medical Bill Workspace employee portal (MED-2) is therefore recorded with
`extractionStatus = UNAVAILABLE` and must be identified manually by the employee
(`POST .../documents/{documentId}/identify`).

This mirrors the `LivenessProvider`/`UnavailableLivenessProvider`/`MinivisionLivenessProvider`
pattern used for the biometric/device anti-spoofing gate (see
docs/security/BIOMETRIC_DEVICE_GATE.md) exactly: a plain interface, a fail-closed `@Component`
default selected via `@ConditionalOnMissingBean(name = "realMedicalDocumentExtractionProviderImpl")`,
and a real implementation (not yet written) that would register itself under that bean name,
config-flag-gated off by default.

## Why no real provider is wired

1. **No vendor has been evaluated or approved.** There is no OCR/document-AI integration anywhere
   in this codebase or `infra/` (confirmed by direct search as part of MED-2's design) - this
   would be a brand-new external dependency, not an existing one being extended.
2. **Data-handling decision required first.** CLAUDE.md's compliance notes flag this system as
   handling Aadhaar-adjacent data with STQC/CERT-In/MeitY expectations ahead of any production
   launch. Medical bills routinely contain patient names, diagnoses, prescriptions, and provider
   details - sending that content to an external OCR/document-AI service (even a reputable one)
   is a data-residency and data-processing-agreement decision for JCI to make explicitly, not an
   implementation detail for this codebase to default into. Until that decision is made and
   recorded (vendor, region of processing, retention, DPA), no real provider may be wired.
3. **Per MEDICAL_WORKFLOW_REQUIREMENTS.md point 1**, the requirement itself is explicit: "If no
   extraction provider is available, provide manual identification/entry and explicitly expose
   extraction as unavailable; do not simulate successful OCR or claim it is implemented." This
   seam, and its single fail-closed implementation, is that explicit exposure.

## Adding a real provider later

Add a `@Component("realMedicalDocumentExtractionProviderImpl") @Profile("!test")` bean of
`MedicalDocumentExtractionProvider`, gated behind its own configuration flag
(e.g. `hrms.medical.extraction.<vendor>.enabled`, off by default), following
`MinivisionLivenessProvider`'s shape: fail closed on any ambiguity (timeout, non-2xx, malformed
response, below-confidence-threshold field), never return a value it isn't confident the vendor
actually read off the document. Record the vendor, data flow, and retention decision in this file
before enabling it anywhere outside a test/sandbox environment.

---

## MED-12B update — 26 October 2026: self-hosted OCR evaluated, built, and wired (still disabled by default)

The "no vendor evaluated" position above is superseded. The user explicitly authorized evaluating
and deploying a **self-hosted** engine (never a cloud vendor; medical documents never leave
local/JCI-controlled infrastructure). `RealMedicalDocumentExtractionProviderImpl`
(`backend/src/main/java/in/gov/jci/hrms/service/`) now exists and is wired through this exact
seam, registered only when `hrms.medical.extraction.local-ocr.enabled=true` (default `false` -
`UnavailableMedicalDocumentExtractionProvider` is what actually serves every request until that
flag is deliberately turned on in an environment that has the service running).

### Evaluation method and measured results

Evaluated on the actual development machine (measured, not assumed): Windows 11, Intel i7-10510U,
4 cores/8 threads @ 1.8GHz, **no GPU**, 15.6GB RAM, Docker Desktop (8 CPUs / ~7.6GB VM). Three
candidates, each in its own pinned Docker container, run against four programmatically-generated
synthetic printed-invoice fixtures with known ground truth (`ocr-eval/fixtures/` - a throwaway
evaluation harness, not shipped) plus a correctness check against that ground truth:

| Engine | Per-page latency (warm) | Peak RSS | Table/line-item result |
| --- | --- | --- | --- |
| **Tesseract** 5.x (apt) | 0.4-0.7s | ~21MB | Text recognition itself was accurate (94%+ word confidence), but a naive column-gap reconstruction heuristic on top of it **measurably dropped the quantity column entirely** on a real table - a genuine functional failure for line-item extraction, not just an inconvenience. |
| **docTR** 1.1.0 (Mindee, torch CPU) | 3.5-4.6s (after a 26.5s one-time model load) | ~1.0GB | Word/line text and quantities were all correctly recognized (verified against ground truth) with per-word confidence and geometry, but docTR has **no native table structure** - reconstructing rows/columns would require building and validating a custom heuristic on its bounding-box output, which was not attempted (out of scope to build *two* unproven heuristics). |
| **PaddleOCR / PP-StructureV3** 3.7.0 (paddlepaddle 3.2.0, paddlex 3.7.2) | 26-124s per page (cold run with network download); **~57s model load / 60-150s first real inference when models are pre-baked**, no network | ~3.75GB | The only candidate with **native table-cell extraction** - produced a genuinely correct structured HTML table (item/qty/unit-amount/discount/net-amount columns, matching ground truth) on 3 of 4 synthetic fixtures outright; the 4th (`hospital_bill_01`) had one header-row misalignment. Item-name text loses inter-word spacing in table cells (a real, documented data-quality limitation). |

**Decision**: per the "escalate only when the measured gap justifies it" rule, Tesseract was
measurably insufficient (lost a whole column) and docTR's table reconstruction was unbuilt and
unproven - neither is a working answer to the actual requirement (itemized medicine/service
lines). PaddleOCR/PP-StructureV3 is the only one of the three that **measurably produces correct
structured line items**, so it was selected despite its much higher resource cost - the cost is a
real, reported constraint (see "Known limitations" below), not a reason to ship something that
doesn't work.

None of the three is a handwriting-recognition system; this was never claimed, and every
handwritten field (prescriptions, handwritten annotations) stays unreadable/manual regardless of
engine.

**Important correction found while building the real service** (not present in the eval-script
numbers above): the eval script ran every image through **one long-lived Python process**, so only
its *first* image paid a slow "cold" cost (~124s) while later images in that same process ran in
26-40s. The real `ocr-service/` deliberately runs each `/extract` call in a **freshly forked child
process** (the only way to get genuine, verified `SIGKILL`-on-timeout cancellation - see
"Deployment" below). Measured directly against the running service: **every single request pays
the slow "cold" cost, not just the first one** - two separate real `/extract` calls in this session
each exceeded the service's own bound (first at 150s, raised to 400s and the second attempt still
did not complete within that budget) and were correctly, verifiably `SIGKILL`'d. This points to
per-process OneDNN kernel/thread state that copy-on-write fork memory sharing does not carry over,
so the model being "already loaded" does not make a forked request fast. This is a genuine
architectural tradeoff (cancellability vs. amortized warm latency) discovered by building and
actually exercising the real service, not assumed - see "Known limitations" for what this means
for the per-request latency this service should be assumed to have in practice.

### Deployment

`ocr-service/` (repo root, sibling to `backend/`/`frontend/`/`infra/`): a small FastAPI service
wrapping PP-StructureV3.
- **Model weights are baked into the Docker image at build time** (`Dockerfile`'s model-warm `RUN`
  step actually constructs the pipeline during `docker build`, forcing every model download to
  happen then) - the running container needs **no network access at all**, confirmed by this
  session's own build log ("Model files already exist. Using cached files").
- **Bound to `127.0.0.1:8088` only** (`docker-compose.yml`'s port mapping) - never published on a
  routable interface.
- **Bounded, actually-cancellable execution**: each `/extract` call runs inference in a forked
  child OS process (inherits the already-loaded model via copy-on-write, so no per-request reload
  cost) with a hard wall-clock deadline; on timeout the child process is `SIGTERM`'d then
  `SIGKILL`'d. This was verified for real in this session: a request that exceeded the service's
  internal bound produced a genuine `FatalError: Termination signal is detected by the operating
  system` / `SIGTERM` abort in the container log - the work actually stopped, not merely the
  caller giving up.
- Max file size (20MB), allowed content types (PNG/JPEG/PDF), and no logging of extracted
  text/images/request bodies (only request id, byte size, timing, status) are enforced in
  `app.py`.
- Semantic field labeling (which table column is "item" vs "net amount", which text line is the
  invoice number) uses a **small, explicitly documented header-synonym/regex heuristic**
  (`parse_markdown` in `app.py`) validated only against this evaluation's synthetic fixtures. Real
  invoices vary far more; this needs re-validation against real (locally processed, never
  committed) samples before being trusted broadly. It never invents a value - an unparseable table
  returns zero lines with a `COULD_NOT_PARSE_TABLE_STRUCTURE` warning, not a guess.

### Java integration

`RealMedicalDocumentExtractionProviderImpl` calls the service over loopback HTTP (Spring
`RestClient`, multipart upload) with its own connect/read timeouts, parses the JSON response into
`ExtractionResult`/`ExtractedLine`, and fails closed (`ExtractionResult.unavailable(...)`) on
**any** ambiguity - connection refused, timeout, non-2xx, malformed JSON, unparseable numbers/dates.
All category mapping, cross-document dedup/reconciliation, and policy logic stays in
`MedicalClaimDraftGenerationService` (Java) - the OCR service only ever turns pixels into
structured text/table rows, never decides anything about reimbursement.

### Real end-to-end verification performed this session — honest result: built and running, not yet a completed extraction

With the container running and healthy (`GET /health` → `{"status":"ok","provider_code":
"paddleocr_pp_structurev3","provider_version":"3.7.0"}`), direct `POST /extract` calls against
`ocr-eval/fixtures/pharmacy_invoice_01.png` were made as genuine live calls (never the test
double). What this actually proved, and what it did not:

- **Proved**: the service builds, bakes its models with no runtime network access, starts, reports
  real health, accepts a real multipart upload, and - critically - its bounded-execution design
  actually works: two separate real requests that exceeded the service's internal deadline (150s,
  then 400s) were genuinely `SIGTERM`/`SIGKILL`'d, confirmed by a real `FatalError: Termination
  signal is detected by the operating system` abort in the container's own log each time. This is
  real evidence the timeout mechanism does what §7 of the implementation plan required, not a
  claim taken on faith.
- **Did not prove**: neither of those two real calls completed within its budget, so **no
  successful real extraction was obtained in this session** - this session's host (see "Known
  limitations" #1-#2) could not complete even one real page within the time available, and running
  the heavier, longer attempt needed to find out exactly how long one real call takes was not
  pursued further after this session's own background-memory-pressure protection killed an
  unrelated backend test run, which took priority to resolve safely. `RealOcrServiceLiveWalkthroughIT`
  (a dedicated, CI-excluded test gated behind `OCR_SERVICE_LIVE_TEST=true`) is written and ready to
  prove a complete real walkthrough (upload → generate → extracted lines matching ground truth →
  accept → submit → frozen provenance) the next time it's run with enough host headroom and
  patience for a multi-minute single-page call.

Per the task's own instruction, **automatic first-draft generation from a real uploaded document is
not marked complete** - the pipeline, the service, and the cancellation safety net are all real and
verified; a complete real extraction is not yet observed.

### Known limitations / exact decisions required before enabling in any shared environment

1. **Resource cost is real, significant, and higher than the eval script suggested.** ~3.75GB peak
   RSS is a floor, not a ceiling tested under load. The eval script's 26-40s "warm" per-page figure
   does **not** carry over to the real service's fork-per-request design - every real request
   observed in this session behaved like a cold first call (150-400+s, see the correction in
   "Evaluation method" above), most likely because per-process OneDNN kernel/thread state isn't
   shared by a fork the way model memory is. This is a genuine, measured architectural tradeoff
   (cancellability vs. amortized latency), not a guess, and makes the realistic per-page latency on
   commodity hardware look considerably worse than the eval script alone implied.
2. **JCI needs to decide on dedicated hardware before enabling this anywhere real users touch** -
   running this alongside the Java backend, Postgres, and everything else on a single dev-class
   machine is workable only for occasional, patient manual testing (confirmed necessary, not just
   assumed, by this session's own near-OOM event on a 15.6GB machine while a large backend test
   suite and this service were both active). More CPU headroom, more RAM, and/or a GPU (not
   evaluated) are the concrete options.
3. **Either the per-request cost must be reduced (e.g. a long-lived pool of pre-warmed worker
   processes recycled between requests instead of forked fresh each time, trading some
   cancellation precision for amortized latency) or callers must be designed around multi-minute
   latency** (the existing bounded two-phase generation design in MED-12A already tolerates this -
   phase 2 holds no database lock - but a multi-minute wait is still a real UX cost the frontend's
   `GENERATION_PENDING` state should be understood to potentially mean literally minutes, not
   seconds, once this is ever enabled).
4. **The header-synonym table parser is a documented, narrow heuristic**, proven only against
   synthetic fixtures with exactly the column headers used in this evaluation ("Item", "Qty",
   "Unit Amt", "Discount", "Net Amt"). Real JCI-area invoices will use different wording, layouts,
   and languages; this parser will under-recognize many of them (returning
   `COULD_NOT_PARSE_TABLE_STRUCTURE`, never a fabricated value) until it is extended and
   re-validated against real, locally-processed samples.
5. **Provider/issuer name extraction is not yet attempted** (`providerName` is always returned
   `null` by the service) - header text parsing for an issuer name proved unreliable enough in
   this evaluation that it was left unimplemented rather than guessed.
6. `hrms.medical.extraction.local-ocr.enabled` stays **`false` by default** pending a decision on
   items 1-5 above. Turning it on is a deliberate operational choice for someone provisioning a
   real deployment, not a default this codebase defaults into.

### 2026-10-26 execution redesign — supersedes per-request cold-start limitation

The local service now uses one spawned, pre-warmed model worker, reused for up to
20 requests. A 400-second inference deadline terminates the worker (kill fallback),
then starts its replacement only after termination. Loading/busy requests are
rejected without an unbounded queue; health remains responsive. See
`ocr-service/README.md` for configuration and repeatable checks.

Seven supervisor tests passed, covering reuse, recycling, timeout termination,
crash recovery, startup failure and concurrent rejection. Two real PaddleOCR
requests against a synthetic printed pharmacy invoice completed in 18.01 and
9.55 seconds using the same worker; both returned three lines totaling INR 185.
Health responded in about 2 ms during inference; observed container memory was
about 3.5 GiB. This supersedes the earlier report of no completed extraction.

This validates execution and this printed fixture only. Real prescription fields,
handwriting, provider-name parsing and the authenticated claim workflow remain
unverified. Shared defaults remain disabled; the local backend override enables
the adapter after backend startup/restart.
