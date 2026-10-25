# Biometric Enrollment, Device Registration & Attendance Anti-Spoofing Gate

**Scope:** menu relocation/rename, Profile-facing biometric enrollment review lifecycle, device
registration (max 2 active devices, mobile-mandatory, server-issued device credential), an admin
review screen, and an 8-point server-side gate that must pass before any biometric attendance
record is created. Migrations `V237`-`V240`. The shipped DEFAULTS are still fail-closed stubs that
always deny (see §3); two configuration-driven real implementations — a CompreFace-backed
`FaceMatchProvider` and a Minivision-backed `LivenessProvider` — now exist but are **off by
default** (§3a/§3b). No platform-attestation vendor (Play Integrity/App Attest) is wired at all.

---

## 1. What already existed vs. what is new

This feature extends two pre-existing systems rather than building parallel ones:

- **Device registration** (`RegisteredDevice`/`registered_devices`, `V38`) already modeled
  per-employee mobile/desktop/biometric-terminal device registration-and-approval for attendance
  punching. `V237` extended its lifecycle (`PENDING_REVIEW`/`APPROVED`/`REJECTED`/`SUSPENDED`/
  `REVOKED`), added the 2-active-device cap + mobile-mandatory rule (service-layer, not a DB
  trigger — see §2), the replacement flow, and the server-issued device credential (asymmetric
  keypair, §4).
- **Biometric identity** (`FaceTemplateService`/`employee_face_templates`, `V120`) already stored
  an on-device-computed face embedding (never an image) and compared it by cosine similarity.
  `V238` added the human-review lifecycle (`PENDING_REVIEW`/`APPROVED`/`REJECTED`/`SUSPENDED`/
  `RE_REGISTRATION_REQUIRED`) and encryption at rest (§5). **Deliberately unchanged**:
  `FaceTemplateService.verify()`/`activeTemplateBytes()`/`activeVersion()` still accept any
  `status='ACTIVE'` template regardless of `review_status` — the general punch pipeline
  (`PunchIngestService`, used by the existing "Facial & Web Punch" page) and the offline identity
  cache are untouched by this feature. The review-status gate applies only to the NEW biometric
  attendance gate (§6), via `FaceTemplateService.activeReviewStatus(employeeId)`.

Both admin review queues (`DeviceReviewQueue.tsx`, `BiometricReviewQueue.tsx`) are shared
components, rendered both as tabs on **User Onboarding and Biometric Registration**
(`/admin/users`, formerly "User & Access Administration") and, for devices, at the standalone
`/admin/attendance/devices` page (**Device Management & Approvals**, moved from "Attendance &
Shifts" to "System Administration" in the sidebar).

## 2. Device cap and mobile-mandatory rule — service layer, not a DB trigger

An employee may have at most 2 devices in the active set (`PENDING_REVIEW`/`APPROVED`) at once,
and at least one `APPROVED` device must be mobile. Both rules are enforced only in
`DeviceRegistrationService`/`RegisteredDeviceService` — **not** a DB-level trigger. An earlier
version of this migration added a cap-enforcing trigger on `registered_devices`, but it broke
several pre-existing device-identity test fixtures (and would equally break any future admin/bulk
import path) that construct `RegisteredDevice` rows directly for reasons unrelated to self-service
registration. If a future change needs this enforced at the DB layer too, scope the trigger
narrowly (e.g. only fire for rows inserted through a specific marker) rather than reinstating a
blanket one.

## 3. Anti-spoofing provider abstraction — fail-closed by construction

Three interfaces, following the existing `RpSenioritySnapshotVerifier`/
`UnavailableRpSenioritySnapshotVerifier`/`SeniorityRegisterAdapterImpl` seam pattern:

| Interface | Default implementation | Alternative real implementation | Behavior |
|---|---|---|---|
| `FaceMatchProvider` | `EmbeddingCosineFaceMatchProvider` (`@Component`, always registered, effectively `@Primary` when CompreFace mode is off) | `CompreFaceFaceMatchProvider` (`@Primary @ConditionalOnProperty(hrms.biometric.compreface.enabled=true)`) — see §3a | Default: real in-house embedding comparator — delegates to `FaceTemplateService`'s cosine-similarity match. CompreFace mode: queries a self-hosted CompreFace Recognition service with a raw probe image instead. |
| `LivenessProvider` | `UnavailableLivenessProvider` (`@Component @Profile("!test") @ConditionalOnMissingBean(name="realLivenessProviderImpl")`) | `MinivisionLivenessProvider` (bean name `realLivenessProviderImpl`, `@ConditionalOnProperty(hrms.biometric.minivision.enabled=true)`) — see §3b | Default: **always denies** (`LIVENESS_PROVIDER_UNAVAILABLE`). Minivision mode: calls a local sidecar wrapping the Minivision Silent-Face-Anti-Spoofing model; still fails closed on any ambiguity. |
| `AttestationProvider` | `UnavailableAttestationProvider` (same pattern, bean name `realAttestationProviderImpl`) | none | **Always denies** (`ATTESTATION_PROVIDER_UNAVAILABLE`). No Play Integrity / App Attest verification is wired. |

**To wire a real vendor:** add a `@Component @Primary @Profile("!test")` bean of the relevant
interface, named so the `@ConditionalOnMissingBean` on the stub above stops matching (mirror
`SeniorityRegisterAdapterImpl`'s own javadoc: *"Replaces the unavailable stub for !test profile."*).
Do not modify the stub itself to return `true` under any condition — `UnavailableProviderStubsTest`
asserts both stubs deny for every input shape, and that test is the single most important one in
this feature.

Tests needing a controllable pass/fail double (e.g. `BiometricAttendanceGateIT`) use
`TestLivenessProvider`/`TestAttestationProvider` (`src/test/java`, `@Profile("test")`), keyed by
employee id and defaulting to deny until a test explicitly calls `forcePass(employeeId)` —
mirroring `TestSeniorityAdapter`'s own pattern.

### 3a. CompreFace mode — a deliberate, scoped departure from "never an image"

`CompreFaceFaceMatchProvider` (off unless `hrms.biometric.compreface.enabled=true` — see
`docker/compreface/README.md` for full local setup, API-key creation, and verification commands)
queries a self-hosted [CompreFace](https://github.com/exadel-inc/CompreFace) Recognition service.
CompreFace compares raw **images**, not pre-computed embeddings, so enabling this provider is not a
transparent swap:

- `FaceMatchProvider.requiredProbeKind()` returns `RAW_IMAGE` for this provider; the gate then reads
  the verify request's `faceProbeImageBase64` field instead of the embedding-only `faceProbeBase64`
  field (`BiometricAttendanceGateService`, gate check #7). A raw probe image therefore transits from
  the mobile client, through this backend (decoded only long enough to validate size/media-type via
  `BiometricCaptureLimits`, then forwarded and discarded), to the CompreFace container — it is
  **never written to disk, the database, or any log** by this codebase, but it does leave the
  embedding-only boundary the rest of the system (`FaceTemplateService`, standard enrolment) keeps.
  **Review this against the compliance posture in CLAUDE.md (Aadhaar-linked data, STQC/CERT-In)
  before enabling it outside local dev.**
- Populating CompreFace's own face gallery (one "subject" per employee, keyed by
  `employeeId.toString()`) is a manual operator step today (CompreFace's own Admin UI/API) —
  `CompreFaceFaceMatchProvider` only queries `/api/v1/recognition/recognize`, it does not enrol.
  A never-enrolled employee and a genuine non-match both resolve to `MISMATCH`, never
  `TEMPLATE_MISSING` (CompreFace's response shape doesn't distinguish the two).
- A vendor failure (unreachable, timeout, non-2xx, malformed JSON, missing API key) throws
  `FaceMatchProviderUnavailableException` rather than returning a `Verification` — the gate catches
  this and denies with the client-facing code `FACE_MATCH_PROVIDER_UNAVAILABLE`, distinct from an
  ordinary `FACE_MISMATCH`. `FaceTemplateService.Result` (the enum the default embedding path
  returns) is intentionally left untouched — it is shared with the general (non-biometric-gate)
  punch pipeline, which never needs an "unavailable" state since its own comparator is in-house math.
- CompreFace's own Postgres holds the enrolled face images in its own storage, outside
  `BiometricTemplateCrypto`'s encryption boundary entirely — a separate operational/compliance
  consideration from the biometric vault described in §5.
- On a successful CompreFace match, the general punch pipeline's own embedding-based re-verification
  (`PunchIngestService.ingest`, which normally re-checks `faceProbeBase64` against
  `policy.faceRequired()`) is bypassed for that one call — there is no embedding to hand it. The
  resulting `MobilePunch.verificationResult` column reads `NOT_PERFORMED` for a CompreFace-gated
  punch (the authoritative verdict lives in the `BIOMETRIC_FACE_MATCH_CHECK` audit event instead,
  see §6a) — a known, intentional difference from the embedding-provider path, not a bug.

### 3b. Minivision mode — local anti-spoofing sidecar

`MinivisionLivenessProvider` (bean name `realLivenessProviderImpl`, off unless
`hrms.biometric.minivision.enabled=true` — see `docker/minivision/README.md` for the exact HTTP
contract, a skeleton FastAPI sidecar, and verification commands) calls a local inference service
wrapping the [Minivision Silent-Face-Anti-Spoofing](https://github.com/minivision-ai/Silent-Face-Anti-Spoofing)
model. Unlike CompreFace, this needed no change to the "never interpret capture content in Java"
boundary — `LivenessAssessmentRequest.frames` was always meant to carry opaque capture bytes to a
vendor SDK; it is now a bounded burst (`BiometricCaptureLimits.MIN_LIVENESS_FRAMES`-`MAX_LIVENESS_FRAMES`,
each frame JPEG/PNG-sniffed and size-capped) instead of one opaque blob, so a future mobile client
can send several still frames across the challenge's cue sequence rather than a single image.

No model weights are downloaded or bundled by this codebase, anywhere — `docker/minivision/` ships
only the HTTP contract and an unfilled skeleton; you obtain weights from the upstream project
yourself. Until filled in, the skeleton sidecar returns HTTP 503, which this provider correctly
treats as `LIVENESS_PROVIDER_UNAVAILABLE` rather than silently passing.

Fails closed on: sidecar unreachable/timeout, non-2xx, malformed JSON, missing `live`/`score`
fields, or `score` below `hrms.biometric.minivision.score-threshold` (default `0.90`) — all
collapse to `LivenessResult.deny(...)`, never a thrown exception past this class's own boundary.
`BiometricAttendanceGateService` distinguishes the vendor-down case
(`reasonCode="LIVENESS_PROVIDER_UNAVAILABLE"`, client-facing code `LIVENESS_PROVIDER_UNAVAILABLE`)
from an ordinary negative liveness verdict (client-facing code `LIVENESS_FAILED`).

### 3c. Environment variables (both off by default)

| Variable | Default | Meaning |
|---|---|---|
| `HRMS_BIOMETRIC_COMPREFACE_ENABLED` | `false` | Master switch for §3a |
| `HRMS_BIOMETRIC_COMPREFACE_BASE_URL` | `http://localhost:8000` | CompreFace front-end/API entry point |
| `HRMS_BIOMETRIC_COMPREFACE_API_KEY` | *(blank)* | Recognition service API key — blank while enabled fails closed (`FaceMatchProviderUnavailableException`), never silently skips the check |
| `HRMS_BIOMETRIC_COMPREFACE_CONNECT_TIMEOUT_MS` / `..._READ_TIMEOUT_MS` | `3000` / `5000` | HTTP timeouts to CompreFace |
| `HRMS_BIOMETRIC_MINIVISION_ENABLED` | `false` | Master switch for §3b |
| `HRMS_BIOMETRIC_MINIVISION_BASE_URL` | `http://localhost:8001` | Local sidecar entry point |
| `HRMS_BIOMETRIC_MINIVISION_SCORE_THRESHOLD` | `0.90` | Minimum liveness score to pass, independent of `live=true/false` |
| `HRMS_BIOMETRIC_MINIVISION_MIN_FRAMES` / `..._MAX_FRAMES` | `1` / `8` | Burst size bounds (also enforced request-side by `BiometricCaptureLimits`) |
| `HRMS_BIOMETRIC_MINIVISION_CONNECT_TIMEOUT_MS` / `..._READ_TIMEOUT_MS` | `3000` / `8000` | HTTP timeouts to the sidecar |

Full local setup and `curl` verification commands for each: `docker/compreface/README.md`,
`docker/minivision/README.md`. Fail-closed contract tests that need neither vendor actually running
(a loopback HTTP server stands in): `mvn -f backend/pom.xml -q test -Dtest=CompreFaceFaceMatchProviderTest,MinivisionLivenessProviderTest`.

## 4. Device credential — asymmetric keypair, not a shared secret

The mobile app generates a keypair itself (ideally hardware-backed — Android Keystore / iOS Secure
Enclave) and submits only the **public key** (`DeviceRegistrationRequest.publicKeyBase64` +
`keyAlgorithm`, currently only `EC_P256`/`SHA256withECDSA` is supported — see
`DeviceCredentialService`). The server never sees or stores a private key. The public key is
attached at registration time (`RegisteredDevice.attachPublicKey`); the server only formally trusts
it — assigning a `credential_id` — once the device is `APPROVED`
(`RegisteredDeviceService.updateStatus`). At attendance time, the device signs a server-issued
challenge nonce with its private key; `DeviceCredentialService.verifySignature` decodes the stored
public key and verifies the signature, failing closed (returns `false`, never throws past its own
boundary) on any missing key, unsupported algorithm, non-`APPROVED` device, or revoked credential.

Re-registering a device (`RegisteredDevice.reRegister`) clears any previously attached public
key/credential — a fresh registration always needs a fresh key submission.

## 5. Encryption at rest

`BiometricTemplateCrypto` is structurally identical to the pre-existing `DocumentVaultCrypto`
(AES-256-GCM, magic-byte detection so a pre-`V238` plaintext template still decrypts, fail-closed
in `staging`/`prod` if unconfigured) but uses **separate key material** — a compromise of the
document vault's key must not also expose biometric templates. Configuration:

- `hrms.biometric-vault.kek-id` / `HRMS_BIOMETRIC_VAULT_KEK_BASE64` (32-byte key, base64) — same
  shape as `hrms.document-vault.kek-id` / `HRMS_DOCUMENT_VAULT_KEK_BASE64`.
- No key rotation mechanism exists for either vault today (neither did `DocumentVaultCrypto`) —
  rotating the key means re-encrypting every row under the new key in a migration; this is a
  follow-up, not implemented here.

Remote-enrollment review media (§7) is encrypted with the same `BiometricTemplateCrypto`, stored
via the existing `DocumentStorageService` (local-filesystem today, same as document uploads).

## 6. The 8-point biometric attendance gate

`BiometricAttendanceGateService.evaluate(...)`, called only from the mobile-app-only
`BiometricPunchController` (`/api/v1/attendance/biometric-punch/challenge` then `/verify`) — there
is deliberately no browser/webcam equivalent; the existing "Facial & Web Punch" page and its
controllers are untouched. Checks run in order, each a hard deny with no accept-by-default path:

| # | Check | Denial code(s) |
|---|---|---|
| 1 | Biometric profile `APPROVED` and active | `BIOMETRIC_PROFILE_NOT_APPROVED` |
| 2 | Current device `APPROVED`, active, and mobile | `DEVICE_NOT_APPROVED`, `DEVICE_NOT_MOBILE` |
| 3 | At least one approved active mobile device exists | `NO_APPROVED_MOBILE_DEVICE` (in practice unreachable once check 2 passes, since check 2 already requires the current device to be mobile — kept as an explicit, independently-tested guard per the acceptance spec, not removed as "redundant") |
| 4 | Current device registered to this employee | `DEVICE_NOT_REGISTERED` |
| 5 | Challenge valid, unexpired, unused (signature-verified) | `CHALLENGE_NOT_FOUND`, `CHALLENGE_EXPIRED`, `CHALLENGE_SIGNATURE_INVALID` |
| 6 | Capture burst well-formed (count/size/media-type), captured within the challenge's TTL window, then liveness / PAD / deepfake-risk passes | `LIVENESS_BURST_INVALID`, `LIVENESS_CAPTURE_WINDOW_INVALID`, `LIVENESS_PROVIDER_UNAVAILABLE`, `LIVENESS_FAILED` |
| 7 | Probe present for the active provider, then facial match passes | `FACE_PROBE_INVALID`, `FACE_MATCH_PROVIDER_UNAVAILABLE`, `FACE_MISMATCH`, `FACE_TEMPLATE_MISSING` |
| 8 | Platform attestation passes | `ATTESTATION_FAILED` |

On any denial, `PunchIngestService.rejectPreGate(...)` writes the same `MobilePunch` evidence shape
a general-pipeline rejection would (`review_status=REJECTED`, a stable `rejectionCode`,
`source='ONLINE'` — reusing the existing `ck_mobile_punches_source` catalogue rather than adding a
new source value) and returns without ever reaching `AttendanceAggregationService` — no
`DailyAttendance` row is touched. On success, the gate delegates to the existing
`PunchSubmissionService.submit(...)`, so idempotency, the duplicate-window, geofence/shift
attribution, and the `DailyAttendance` sync are the pipeline's, never duplicated.

**Challenge single-use**: `attendance_biometric_challenges` (`V239`) has a DB trigger blocking any
mutation of a row once `status='CONSUMED'` — a verified challenge can never be replayed, even if
application code has a bug. `BiometricAttendanceGateIT.replayingAConsumedChallenge_isDenied_...`
proves this end-to-end with a real signature.

### 6a. Capture contract hardening and audit events

- **Nonce/challenge binding**: the device signature over the challenge nonce (check #5) remains the
  only *cryptographically* bound evidence — that protocol change lives in the mobile client, out of
  scope here. On top of it, the gate now passes the same `sessionRef` the signature was checked
  against through to `LivenessProvider`/`AttestationProvider` as a correlation identifier, and
  enforces **temporal** binding: every frame's timestamp must fall within
  `[now - BIOMETRIC_CHALLENGE_TTL_SECONDS, now + 5s]`, denying `LIVENESS_CAPTURE_WINDOW_INVALID`
  otherwise — a burst captured well before or after the challenge window cannot be the one that was
  live-captured for it, even without a per-byte signature.
- **Payload limits & media types**: `BiometricCaptureLimits` is the single place bounding frame
  count (1-8), per-frame/probe decoded size (≤1.5MB), and media type (JPEG/PNG magic-byte sniffed,
  never trusting a claimed content-type) — enforced both by `BiometricPunchVerifyRequest`'s bean
  validation (request shape) and again inside whichever provider decodes the bytes (defensive,
  fail-closed on any mismatch: `LIVENESS_BURST_INVALID` / `FACE_PROBE_INVALID`).
- **Expiry & idempotency**: covered by the challenge TTL (check #5) plus the capture-window check
  above for the biometric-specific evidence, and by the general pipeline's existing
  `clientUuid`/duplicate-window idempotency (`PunchSubmissionService`) for the punch itself — neither
  is duplicated here.
- **Audit events**: `BiometricAttendanceGateService` writes one `AttendanceAuditService.record(...)`
  event per vendor-seam decision — `BIOMETRIC_LIVENESS_CHECK`, `BIOMETRIC_FACE_MATCH_CHECK`,
  `BIOMETRIC_ATTESTATION_CHECK` — carrying only employee id, device id, and the outcome/reason code,
  **never** capture bytes or the probe/embedding itself (see `AttendanceAuditService`'s own class
  javadoc, unchanged, and `CompreFaceFaceMatchProviderTest`/`MinivisionLivenessProviderTest`'s
  "never logs the raw bytes" tests for the vendor-call logging itself).
- **Distinct client-facing errors**: enrolment-pending (`BIOMETRIC_PROFILE_NOT_APPROVED`),
  device-not-approved (`DEVICE_NOT_APPROVED`/`DEVICE_NOT_MOBILE`/`DEVICE_NOT_REGISTERED`),
  liveness-denied (`LIVENESS_FAILED`) vs. liveness-provider-down (`LIVENESS_PROVIDER_UNAVAILABLE`),
  and face-mismatch (`FACE_MISMATCH`) vs. face-match-provider-down
  (`FACE_MATCH_PROVIDER_UNAVAILABLE`) are now all distinguishable codes, each with its own
  client-safe message in `BiometricPunchController.rejectionMessage(...)`.

### Policy keys (`attendance_engine_policy`, `V239`)

| Key | Default | Effect |
|---|---|---|
| `BIOMETRIC_CHALLENGE_TTL_SECONDS` | `60` | Challenge validity window |
| `BIOMETRIC_CHALLENGE_RATE_LIMIT_PER_MINUTE` | `10` | Per (employee, device) challenge-issuance limit |
| `BIOMETRIC_LIVENESS_REQUIRED` | `true` | Gate denies unless `LivenessProvider` passes — always-deny with the default stub, or the real Minivision verdict when `hrms.biometric.minivision.enabled=true` (§3b) |
| `BIOMETRIC_ATTESTATION_REQUIRED` | `true` | Same, for `AttestationProvider` |

Both `_REQUIRED` flags exist so a real vendor integration can be rolled out gradually (wire the
real bean, leave the flag `true`) without needing a second migration to introduce the flag itself —
they are not an invitation to flip them `false` in production while the stubs are still deny-only,
since that would simply skip checks 6/8 rather than make them pass.

## 7. Remote-enrollment review media — off by default

Standard enrollment stays embedding-only (no image/video ever reaches the server — preserves
`FaceTemplateService`'s original guarantee). A separate `REMOTE` enrollment mode
(`BiometricEnrollmentMode`) may additionally attach a short encrypted liveness clip for **one-time
identity verification when in-person enrollment isn't possible**, gated by
`BIOMETRIC_REMOTE_REVIEW_MEDIA_ENABLED` (`attendance_engine_policy`, default `false`):

- Visible only to the one `SYSTEM_ADMIN`/`HR_ADMIN` **assigned** to that specific review
  (first-to-claim via `POST /api/v1/admin/biometric/{employeeId}/claim`; only `SYSTEM_ADMIN` may
  reassign a stuck claim). Not visible to any other admin, even one with `BIOMETRIC_REVIEW_APPROVE`.
- Hard-deleted (`DocumentStorageService.purge`, not merely marked) the moment that review is
  decided (`BiometricReviewService.approve/reject/suspend/requireReRegistration` all call
  `BiometricReviewMediaService.purgeForEmployee`) — never retained as part of the permanent record,
  which stores only the encrypted template, the decision, the approver, the timestamp, and audit
  metadata.
- A failsafe (`BiometricReviewMediaPurgeOrchestrator`, hourly `@Scheduled`) purges any media whose
  review is never decided within `BIOMETRIC_REMOTE_REVIEW_FAILSAFE_PURGE_HOURS` (default `72`) and
  flags that enrollment `RE_REGISTRATION_REQUIRED`.

## 8. Permissions (`V237`)

`DEVICE_REVIEW_VIEW`, `DEVICE_REVIEW_APPROVE`, `BIOMETRIC_REVIEW_VIEW`, `BIOMETRIC_REVIEW_APPROVE` —
granted only to `SYSTEM_ADMIN` and `HR_ADMIN`. The pre-existing `ATTENDANCE_FACE_REVOKE` grant to
`HR_ADMIN_PERS` (from `V120`) was revoked and `AttendanceIdentityController`'s `/face/revoke`
endpoint now requires `BIOMETRIC_REVIEW_APPROVE` instead, so there is one consistent biometric
authority policy everywhere rather than two overlapping ones.

## 9. Frontend scope note

The original design anticipated a browser-based guided-capture component for both enrollment and
attendance capture. The anti-spoofing requirement is explicit that both are **mobile-app-only** ("no
browser/webcam/video-call workflow"), and no real on-device face-embedding model is available to
this web frontend regardless. `ProfileBiometricRegistrationPage.tsx` is therefore status-only (shows
the 6 states, rejection/suspension reason, and directs the user to the mobile app) and requests no
camera access; no browser-based punch-capture component was built. `BiometricPunchController` exists
so a future native mobile app can call it.

## 10. Known follow-ups (not built here)

- No `AttestationProvider` vendor at all (Play Integrity / App Attest) — see §3. `LivenessProvider`
  and `FaceMatchProvider` now each have a real, configuration-driven, **off-by-default**
  implementation (§3a/§3b); neither is enabled for any environment by default, and enabling
  CompreFace mode is a scoped departure from the embedding-only guarantee (§3a) that needs its own
  compliance review before use beyond local dev.
- **No native mobile app exists** to actually produce a frame burst, an attestation token, or a
  device-signed challenge response in the field — `BiometricPunchController` exists so a future
  native app can call it, but nothing in this codebase (including the two new sidecars above) stands
  in for that client. Both sidecar setups (`docker/compreface/`, `docker/minivision/`) are local
  backend-seam testing aids, not a path to a production biometric punch on their own.
- No automated CompreFace enrolment pipeline from `FaceTemplateService` — populating CompreFace's
  gallery is a manual operator step (§3a).
- The Minivision sidecar skeleton (`docker/minivision/app/main.py`) ships unfilled by design — no
  model weights are downloaded or bundled anywhere in this codebase.
- No key-rotation mechanism for either encryption vault (`DocumentVaultCrypto` or
  `BiometricTemplateCrypto`).
- `DEVICE_BINDING_REQUIRED` (general punch pipeline flag, `V120`) remains independent of this
  feature's gate, which always enforces device binding regardless of that flag's value.
- The capture-window binding in §6a is backend-only (frame timestamps vs. the challenge TTL) — it is
  not a cryptographic binding of the capture bytes to the nonce, since that requires a mobile-client
  protocol change (signing frames+nonce together) that is out of scope without a native app.
