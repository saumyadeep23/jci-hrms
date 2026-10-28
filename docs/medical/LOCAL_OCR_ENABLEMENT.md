# Local OCR enablement — 26 October 2026

The user explicitly requested OCR enablement. The existing OCR container
`ocr-service-medical-ocr-service-1` was started, preserving the loopback-only
`127.0.0.1:8088` publish. Health returned HTTP 200, provider
`paddleocr_pp_structurev3`, version `3.7.0`, schema `1`.

`backend/config/application.properties` enables the real adapter for local
development when Spring Boot is started from `backend/`. This external file is
not packaged into the application JAR; the shared packaged configuration remains
disabled by default. Environment/command-line overrides still take precedence.

Local bounds: 420-second per-document backend timeout, 900-second total run,
at most 3 documents / 6 pages. These accommodate the existing OCR worker's
400-second hard deadline. They do not make OCR faster or guarantee extraction.

Run the backend from `backend/` with its normal existing database/vault/auth
configuration. Restart it if already running. A rebuild is not needed solely for
this external properties file, but the latest application code and migrations
must be present. The local backend was not listening on `127.0.0.1:8080` during
the initial enablement check; no authenticated end-to-end claim test was claimed.

The OCR service currently has known processing-time and parser limitations
documented in MEDICAL_DOCUMENT_EXTRACTION_PROVIDER.md. Enabling the adapter does
not establish support for patient/doctor/prescribed medicine/test extraction from
real handwritten prescriptions. Test outputs must be reviewed.

To disable locally, set `hrms.medical.extraction.local-ocr.enabled=false` in the
external properties file and restart the backend. To stop OCR, use Docker Compose
stop for the `ocr-service/` project. No real medical documents were sent to an
external service during enablement.

2026-10-26 follow-up: replaced per-request model loading with one pre-warmed
worker, recycled after 20 requests or terminated/replaced on a 400-second timeout.
Seven supervisor tests passed. Real PaddleOCR extracted the synthetic printed
invoice twice (18.01 / 9.55 seconds, same worker, three lines / INR 185).
The local Docker image was rebuilt and the service restarted. Backend startup
is still required for an authenticated application test. Prescription-field
accuracy remains unverified. Operational details: `ocr-service/README.md`.
