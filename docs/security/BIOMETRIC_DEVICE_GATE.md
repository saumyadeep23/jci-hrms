# Biometric Enrollment, Device Registration & Attendance Anti-Spoofing Gate

**Scope:** menu relocation/rename, Profile-facing biometric enrollment review lifecycle, device
registration (max 2 active devices, mobile-mandatory, server-issued device credential), an admin
review screen, and an 8-point server-side gate that must pass before any biometric attendance
record is created. Migrations `V237`-`V240`. No real liveness/PAD/deepfake or platform-attestation
vendor is wired in this codebase — the shipped defaults are fail-closed stubs that always deny; see
§3.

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

| Interface | Default implementation | Behavior |
|---|---|---|
| `FaceMatchProvider` | `EmbeddingCosineFaceMatchProvider` (`@Component`, always registered) | **Real** comparator — delegates to `FaceTemplateService`'s existing cosine-similarity match. Not a stub; there is no vendor seam needed here unless a different comparison algorithm is ever wanted. |
| `LivenessProvider` | `UnavailableLivenessProvider` (`@Component @Profile("!test") @ConditionalOnMissingBean(name="realLivenessProviderImpl")`) | **Always denies** (`LIVENESS_PROVIDER_UNAVAILABLE`). No PAD/deepfake-risk vendor is wired. |
| `AttestationProvider` | `UnavailableAttestationProvider` (same pattern, bean name `realAttestationProviderImpl`) | **Always denies** (`ATTESTATION_PROVIDER_UNAVAILABLE`). No Play Integrity / App Attest verification is wired. |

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
| 6 | Liveness / PAD / deepfake-risk passes | `LIVENESS_FAILED` |
| 7 | Facial match passes | `FACE_MISMATCH`, `FACE_TEMPLATE_MISSING`, `FACE_PROBE_INVALID` |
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

### Policy keys (`attendance_engine_policy`, `V239`)

| Key | Default | Effect |
|---|---|---|
| `BIOMETRIC_CHALLENGE_TTL_SECONDS` | `60` | Challenge validity window |
| `BIOMETRIC_CHALLENGE_RATE_LIMIT_PER_MINUTE` | `10` | Per (employee, device) challenge-issuance limit |
| `BIOMETRIC_LIVENESS_REQUIRED` | `true` | Gate denies unless `LivenessProvider` passes — effectively always-deny today since no vendor is wired |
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

- No real `LivenessProvider`/`AttestationProvider` vendor — see §3.
- No key-rotation mechanism for either encryption vault (`DocumentVaultCrypto` or
  `BiometricTemplateCrypto`).
- `DEVICE_BINDING_REQUIRED` (general punch pipeline flag, `V120`) remains independent of this
  feature's gate, which always enforces device binding regardless of that flag's value.
