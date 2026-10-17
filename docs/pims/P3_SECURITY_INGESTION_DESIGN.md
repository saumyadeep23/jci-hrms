# P3 Security Ingestion Design Gate

## 1. Executive Decision

**P3-D = PASS — READY FOR P3 IMPLEMENTATION.** P3 shall add one `PersonalFileSecurityAdmissionService`, orchestrated by the existing `PersonalFileService` immediately before an accepted version is created or stored. It is not a lifecycle, PIMS-verification, or vault redesign.

## 2. Scope and Non-Scope

P3 covers notice acknowledgement, malware/redaction admission, safe temporary processing, security events, time-health telemetry and tamper evidence. It does not implement retention, purge, a raw-document archive, SIEM export, a scanner/OCR vendor, an unlock path, or a second document repository.

## 3. Accepted P1/P2/P6 Baseline

P1 owns actor/subject separation, scope, `PERSONAL_FILE_VERIFY`, self-decision denial and verification audit. P2 owns chains, replacement, current/superseded semantics, capabilities and encrypted storage. P6 only references ePF evidence and remains a separate PIMS-data-verification state machine.

## 4. Current ePF Ingestion Call Graph

### Initial upload

`POST /api/v1/employees/{employeeId}/personal-file` → `PersonalFileController.upload` → `PersonalFileService.upload` → type lookup → private `ingest` (dates, declared MIME, size, `MultipartFile.getBytes`, signature, filename sanitisation, SHA-256) → `DocumentStorageService.store` → `LocalStorageServiceImpl.store` → AES-GCM `DocumentVaultCrypto.encrypt` → `EmployeeDocument` creation, chain UUID/v1/uploader assignment → repository save → response. The current code writes the encrypted object **before** the row is saved and does not clean a successful object if the later DB transaction fails. It has no P3 audit event.

### Replacement upload

`POST …/{documentId}/replacements` → controller → `PersonalFileService.replace` → authorise URL subject → source/type/metadata checks → PostgreSQL advisory chain lock → fresh chain read → stale/head/pending/current rules → shared `ingest` → create V(n+1), PENDING/non-current → `saveAndFlush` → encrypted `storage.store` → replacement business audit → response. On storage failure the transaction rolls back the row. The initial and replacement paths share validation/hash logic but not the ordering of storage and persistence.

## 5. Current Transaction and Storage Boundaries

`upload` and `replace` are transactional. Vault writes are filesystem operations and are not transactional. `LocalStorageServiceImpl` encrypts immediately at `store`; it has no delete/compensation operation. The vault uses AES-GCM with a random nonce; the current implementation uses its configured key envelope and keeps keys out of the database. There is no temporary-file abstraction; upload bytes are held in memory today.

## 6. P3 Target Security-Admission State Model

Security admission is distinct from documentary verification and PIMS verification. An upload is `ADMITTED`, `REJECTED`, or `REVIEW_REQUIRED` before any ordinary ePF version exists. Only `ADMITTED` creates an `EmployeeDocument`, which then starts P2 `PENDING` documentary verification. PIMS verification stays independent.

## 7. Initial Upload Target Flow

Authenticate/authorise → resolve server-selected active notice and a valid acknowledgement → existing metadata/signature validation → bounded isolated temporary processing → scan → type policy/redaction → post-transform validation/hash → short transaction creates metadata and stores encrypted admitted output with compensation → business audit and security success event. Any non-admitted result leaves no `EmployeeDocument`.

## 8. Replacement Upload Target Flow

Do not hold P2’s advisory lock during scan/redaction. Perform security admission first against the authenticated actor, subject and source type. On success, acquire the current P2 chain lock, freshly re-read and revalidate head/stale/pending rules, then allocate and persist V(n+1). A non-admitted V2 creates no ordinary version, so V1 remains verified/current. A concurrent successful request wins the existing one-pending constraint; the loser receives P2’s 409 conflict and may retry using a new idempotency key.

## 9. D1 — Pipeline Location

Choose **Option B**: `PersonalFileService` remains the P2 orchestrator and invokes a dedicated `PersonalFileSecurityAdmissionService` from the existing shared `ingest` seam. It owns policy/notice checks, temporary processing and safe results; `PersonalFileService` owns P2 authorisation, chains, entity creation, storage and business audit. This avoids a second upload path and preserves P2 signatures/lifecycle responsibility.

## 10. D2 — Security Admission Contract

`SecurityAdmissionRequest`: actor employee id, subject employee id, document type id/code, source (`INITIAL`/`REPLACEMENT`), upload correlation UUID, server-resolved active-notice reference, and a bounded input stream/temp handle. It contains no client-supplied actor or lifecycle values. `SecurityAdmissionResult`: `ADMITTED` with a safe transformed temporary handle, declared/actual MIME, safe filename, digest and processing summary; otherwise a safe category only (`REJECTED_MALWARE`, `REJECTED_SECURITY`, `REVIEW_REQUIRED`, `PROCESSING_FAILED`). Never return extracted text or identifiers.

## 11. D3 — EmployeeDocument Creation Point

Create no normal `EmployeeDocument` before `ADMITTED`. Initial chain UUID/v1 is allocated only in the short accepted transaction. Replacement version is allocated only after admission and the chain’s existing lock/re-read. Failed malicious/review/scan requests do not consume ordinary versions, appear in history, or satisfy evidence.

## 12. D4 — Version Allocation and Concurrency

External scan/redaction runs outside a database transaction. After admission, replacement uses P2’s advisory lock and existing partial unique pending index. Add an intake idempotency UUID unique per actor/subject/source request in V137; a retry returns the completed accepted result when present, otherwise safely re-runs or reports the recorded terminal intake outcome. No long transaction spans a scanner call.

## 13. D5 — Privacy Notice and Acknowledgement

Use separate, versioned notice and acknowledgement records, not columns on `EmployeeDocument`. A server selects one effective active notice. An acknowledgement records notice id/version, actor, subject, upload correlation id, displayed/acknowledged UTC timestamps and source. Upload accepts only an acknowledgement created for that actor, subject, correlation and active notice; consumed acknowledgement uniqueness prevents replay for a different upload. Terminology is **privacy notice acknowledged**, not consent.

## 14. D6 — Malware Scanner Seam

`MalwareScanner.scan(ScanRequest)` returns `CLEAN`, `MALICIOUS`, `SUSPICIOUS`, `ERROR`, `TIMEOUT`, or `SCANNER_UNAVAILABLE`, with provider/engine/signature metadata limited to safe values. Only `CLEAN` admits. The adapter enforces configured timeout; production lacks an always-clean fallback. Production starts with ePF admission disabled/fail-closed when scanner configuration/health is unavailable; a named test-profile fake is deterministic and cannot activate in production.

## 15. D7 — Identity Redaction Seam

`RedactionPolicyResolver` reads a controlled document-type policy. `DocumentRedactionService.redact` returns `NOT_REQUIRED`, `REDACTED`, `NO_SENSITIVE_IDENTIFIER_FOUND`, `REVIEW_REQUIRED`, or `FAILED`, with policy version and confidence band but no OCR text/identifier. A policy requiring masking accepts only `REDACTED` with required checks satisfied; uncertain/failed outcomes are not admitted. Aadhaar display output, when policy requires it, retains only last four (`XXXXXXXX1234`); full values are never metadata.

## 16. D8 — Raw/Temporary File Lifecycle

Incoming plaintext is written once to a restricted, random-named temp file under a configured processing root. Scanner and redactor read that handle; a redacted output receives a separate random temp handle. Before authoritative storage, the original is deleted; after vault storage, the transformed handle is deleted in `finally`. Exceptions attempt both deletes and emit `TEMP_CLEANUP_FAILED` if either fails. Process crashes can leave artifacts until a bounded startup sweeper removes expired files; application deletion is not forensic secure erase. No raw number is in names, logs, keys, events or client state.

## 17. D9 — Quarantine Model

Choose **metadata-only intake/quarantine (Option A)**. Do not persist unsafe/raw binary. Terminal failed/review intake metadata is retained for controlled operational evidence and future P4 disposition hooks; ordinary ePF endpoints cannot discover, preview, download, verify or link it. Human raw-content review is deferred pending a separately approved isolated-review infrastructure and BCR.

## 18. D10 — REVIEW_REQUIRED Semantics

`REVIEW_REQUIRED` is a terminal non-authoritative intake state, not P2 `PENDING`. It stores safe reason/policy/correlation metadata only. No reviewer role or promotion route is implemented in P3; resubmission creates a new intake. If later approved, `PERSONAL_FILE_SECURITY_REVIEW` may be introduced unassigned with an isolated-review workflow.

## 19. D11 — Security Event Model

Add `SecurityEventService` and durable `security_events`: category, severity, actor/subject ids where known, resource type/id only after admission, UTC timestamp, correlation UUID, safe outcome/reason and sanitized JSON context. Events include malware, suspicious/timeout/unavailable scanner, redaction fail/review, cleanup fail, vault integrity fail, denied BOLA access, config change and time-sync unhealthy. No extracted contents, filenames with identifiers, keys or credentials.

## 20. D12 — Event Transaction Semantics

Admission rejection and cleanup/time failures use `REQUIRES_NEW` so evidence survives an ingestion rollback. Accepted-admission success is recorded only after vault/object plus metadata success; use the accepted transaction or an after-commit event. Event persistence failure must not claim success: reject the upload before entity admission where possible; if after-commit delivery fails, emit a local operational alarm and record the condition on retry. Do not roll back a correctly committed document merely because an after-commit telemetry sink is unavailable.

## 21. D13 — Tamper-Evident Logging

Events form per-day, per-stream hash chains (`stream_key`, monotonic sequence, previous hash, event hash). Hash the canonical safe payload, prior hash and sequence. A short transaction locks only that stream-head row; verification recomputes chain hashes. This is tamper evidence, not prevention against a privileged DB administrator and not a blockchain.

## 22. D14 — Trusted Time / NTP Boundary

P3 services use injected `Clock.systemUTC()` in production and fixed clocks in tests. `TimeSyncHealthProvider` exposes `HEALTHY`, `UNHEALTHY`, or `UNKNOWN` plus configured source metadata; it does not run OS commands. NTP synchronisation remains deployment responsibility. Material unhealthy/unknown states generate safe events and may fail closed for new admission according to application policy.

## 23. D15 — Configuration Ownership

| Ownership | Values |
|---|---|
| Database | notice versions, type redaction policy/version, active flags, intake/event state |
| Application config | scanner adapter/mode/timeout, temp root/max age, time-health thresholds, admission activation |
| External secret | scanner credentials, vault KEK |
| Infrastructure | scanner service, NTP daemon/source, SIEM/WORM export |

## 24. D16 — Failure-State Matrix

| Stage | Failure/result | DB/file state | Event/retry |
|---|---|---|---|
| Notice | missing/stale | no document; no temp | safe rejection; acknowledge then retry |
| MIME/signature/temp write | invalid/error | no document; delete temp | security failure; retry only operational error |
| Scan | malicious/suspicious/timeout/unavailable/error | intake terminal only; delete temp | `REQUIRES_NEW`; resubmit after remediation |
| Redaction | failed/review | intake terminal only; delete temps | `REQUIRES_NEW`; resubmit |
| Vault/encryption | failure | no row; compensation delete object/temp | event; retryable |
| DB persist | failure after vault | no row; compensation delete object | event; retryable idempotently |
| Audit | failure | rollback accepted transaction | operational/security event |
| Event/cleanup | failure | no accepted state change for pre-admission event; cleanup alarm otherwise | retry/operational alert |

## 25. D17 — Idempotency and Retry

P2 has no client idempotency key; its replacement uniqueness handles concurrency only. P3 adds an opaque UUID upload correlation/idempotency key, never a filename/hash/identity number. An intake unique key covers actor, subject, source document (nullable initial), and client key. A client timeout polls safe intake status; it cannot create a duplicate V2.

## 26. D18 — Audit vs Security Event Matrix

| Situation | Business audit | Security event |
|---|---|---|
| admitted upload/replacement | existing document CREATE | admission success summary optionally |
| verify/reject/supersede | existing P1/P2 audit | none by default |
| malware/redaction/scanner refusal | no ordinary document audit | required |
| BOLA/denied content/security access | no state-change audit | required safe denial |
| config change | existing config audit | required security config event |

## 27. D19 — Capability Integration

No P2 capability is added for P3-D. Security intakes are not `EmployeeDocument` versions and therefore receive no normal preview/download/verify/history capability. A future security-review capability is deliberately deferred; SYSTEM_ADMIN gains none.

## 28. D20 — Frontend Contract

Expose active notice as safe text/version/contact metadata; submit acknowledgement to obtain an opaque upload correlation. Upload/replacement sends that correlation, displays only safe terminal categories, and offers resubmission. It stores no notice acknowledgement, document plaintext, extracted text or identity data in browser storage/telemetry.

## 29. Proposed V137 Schema

Minimum objects: `privacy_notices` (id, code, version, effective window, active, rendered text/contact, version); `privacy_notice_acknowledgements` (notice FK, actor/subject FK, correlation UUID, displayed/acknowledged UTC, source, consumed timestamp; unique correlation); `personal_file_security_intakes` (correlation UUID PK, actor/subject/source-document/type FKs, source kind, state, safe reason, policy/scan metadata, timestamps, admitted document FK nullable; unique idempotency tuple); `security_events` (id, stream/date key, sequence, prior/event hash, category/severity, actor/subject/resource refs, correlation, safe context, UTC); and `security_event_stream_heads`. Add document-type redaction policy fields or a small policy table if configuration requires versioning; prefer a policy table to avoid document-type overload. Add `PERSONAL_FILE_SECURITY_REVIEW` and `PERSONAL_FILE_SECURITY_CONFIG` permissions unassigned. Checks restrict enum-like states; FK/indexes cover correlation, subject/time, active notice, and stream sequence. No trigger is needed beyond unique/integrity constraints.

## 30. Existing Document / Legacy Treatment

Existing P1/P2 versions remain readable under their existing access rules and are marked implicitly `LEGACY_PRE_P3` by absence of intake/security metadata. V137 must not claim historical scanning, notice or redaction. No automatic rescan/rewrite occurs. Every replacement after activation uses P3 admission.

## 31. Rollout and Activation Strategy

Deploy V137 → deploy disabled admission code → configure scanner/temp/time provider and active notice → health-check scanner/time → enable admission server-side → enable UI. If configuration/health is absent after activation, uploads fail closed; no period permits normal upload without P3.

## 32. RBAC / Permission Additions

Existing P1/P2 upload/view/verify scope gates remain. Proposed permissions are `PERSONAL_FILE_SECURITY_CONFIG` (ALL_JCI configuration) and future `PERSONAL_FILE_SECURITY_REVIEW`; neither is assigned in V137. SYSTEM_ADMIN is not implicitly granted content/config/review authority.

## 33. Testability Architecture

Use profile-scoped `FakeMalwareScanner`, `FakeDocumentRedactionService`, fixed `Clock`, fake time-health provider, temporary directory storage and a repository-backed event verifier. Production adapters must fail closed when absent. Test initial and replacement path through the same admission service, including V1 preservation and no normal row/object for failures.

## 34. Threat Analysis

| Threat | Control / residual risk / test |
|---|---|
| T1 malware | scanner CLEAN-only; provider detection limits remain; fake malicious result rejects |
| T2 API notice bypass | server acknowledgement/correlation validation; direct API denied |
| T3 raw Aadhaar logs | no extracted text persistence; synthetic-value leakage assertions |
| T4 failed V2 disrupts V1 | no version pre-admission; V1-current regression test |
| T5 concurrent replacement | P2 short lock/index after admission; parallel admission test |
| T6 scanner unavailable | fail closed; fake unavailable test |
| T7 uncertain redaction | metadata-only review intake; no normal document test |
| T8 quarantine BOLA | no ordinary route, subject/scope-gated future status only; HTTP denial test |
| T9 SYSTEM_ADMIN access | no implicit permission; scope test |
| T10 temp leftovers | finally+sweeper/event; forced exception test |
| T11 vault then DB failure | delete compensation/event; storage fault test |
| T12 DB then vault failure | change accepted ordering/compensation; storage fault test |
| T13 event tampering | hash-chain verifier detects; mutation test |
| T14 clock drift | health provider/event; fixed-clock test |
| T15 replay | intake idempotency key; duplicate request test |

## 35. BCR_PENDING

Approved notice text/contact; document types requiring masking; redaction confidence; scanner provider/SLA; human review owner; SIEM destination; approved NTP sources. These do not alter fail-closed technical defaults.

## 36. Infrastructure/Deployment Dependencies

Scanner endpoint/credentials, restricted processing volume, scheduled temp sweeper, NTP health signal and optional later SIEM/WORM export are deployment dependencies. SIEM export is asynchronous and never an upload dependency.

## 37. P4 Handover

Intakes/events retain lifecycle timestamps, owner and correlation needed for P4 retention/disposition. P3 does not purge authoritative documents or define legal holds.

## 38. Implementation File Plan

Modify `PersonalFileService` (orchestrator call, safe compensation; high P2 risk; P1/P2 regression), `PersonalFileController` (notice correlation only; controller tests), `DocumentStorageService`/`LocalStorageServiceImpl` (delete/atomic write; vault tests), `DocumentType`/configuration DTO/service (policy; config tests), and application configuration (production fail-closed tests). Create V137; privacy/intake/event entities/repositories/DTOs; admission, scanner, redaction, temp, event, time-health services/adapters; privacy/security controllers; P3 unit/controller/PG16 ITs; bounded upload UI changes. No P1 verification service or P6 source changes are planned.

## 39. P3 Implementation Sequence

P3.1 V137 entities/policy and PG bootstrap tests. P3.2 notice API/acknowledgement and direct-API denial tests. P3.3 scanner/redaction/temp interfaces with test adapters. P3.4 admission orchestration/failure semantics. P3.5 initial then replacement integration and V1/V2 regression. P3.6 events/hash chain/time health. P3.7 minimal UI. P3.8 P3, P1+P2, P6 smoke and frontend regressions. Stop on any lifecycle/security regression; do not weaken controls.

## 40. Design Gate Decision

One shared admission pipeline, post-admission entity/version allocation, metadata-only review intake, short P2 chain locking, server-side notice acknowledgement, CLEAN-only scanner, policy-driven redaction, UTC/time-health boundary and tamper-evident local events are implementation-ready. P2’s V1/V2 invariant is preserved by design.
