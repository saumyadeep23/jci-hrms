# Local CompreFace setup (hrms.biometric.compreface.*)

Backs `CompreFaceFaceMatchProvider` (an alternative, **off-by-default** `FaceMatchProvider` - see
`docs/security/BIOMETRIC_DEVICE_GATE.md` for why enabling it is a deliberate departure from the
default "never a raw image" guarantee). Local/dev use only - this directory is not wired into CI or
any deployment pipeline.

## 1. Start CompreFace

```
docker compose -f docker/compreface/docker-compose.yml up -d
```

`docker-compose.yml` here is a best-effort reconstruction of CompreFace's own documented
architecture (postgres + admin + api + core + fe services), not a verbatim copy fetched from the
upstream project - **before using this for anything beyond a quick local smoke test, compare it
against the current `docker-compose.yml` published at <https://github.com/exadel-inc/CompreFace>**
and update the image tags to a release you've actually chosen.

Wait for all containers healthy, then open `http://localhost:8000` (the `compreface-fe` service) in
a browser.

## 2. Create a Recognition service and API key

1. Register an admin account on first load.
2. Create an **Application**.
3. Inside it, add a **Face Recognition** service.
4. Copy that service's API key - this is `HRMS_BIOMETRIC_COMPREFACE_API_KEY`.

## 3. Enrol employee faces into CompreFace's own gallery (manual, for now)

`CompreFaceFaceMatchProvider` only **queries** `/api/v1/recognition/recognize`; it does not enrol
faces. For each employee you want to test against, add their face via CompreFace's own API or UI,
using **the employee's numeric `employeeId` (as a string) as the CompreFace "subject" name** - that
is the identifier `CompreFaceFaceMatchProvider.interpret(...)` compares the recognized subject
against. Example (replace `<API_KEY>` and `<EMPLOYEE_ID>`):

```
curl -X POST "http://localhost:8000/api/v1/recognition/faces?subject=<EMPLOYEE_ID>" \
  -H "x-api-key: <API_KEY>" \
  -F "file=@/path/to/employee-reference-photo.jpg"
```

## 4. Point the backend at it

```
HRMS_BIOMETRIC_COMPREFACE_ENABLED=true
HRMS_BIOMETRIC_COMPREFACE_BASE_URL=http://localhost:8000
HRMS_BIOMETRIC_COMPREFACE_API_KEY=<the key from step 2>
```

Restart the backend. `EmbeddingCosineFaceMatchProvider` stays registered but is no longer `@Primary`
for the gate - `CompreFaceFaceMatchProvider` is now the active `FaceMatchProvider`, and gate check #7
reads `faceProbeImageBase64` from the verify request instead of the embedding field.

## 5. Verify

```
curl -s -X POST "http://localhost:8000/api/v1/recognition/recognize?limit=1&prediction_count=1&face_plugins=" \
  -H "x-api-key: <API_KEY>" \
  -F "file=@/path/to/a-probe-photo.jpg" | jq .
```

You should see `result[0].subjects[0].subject` equal to the `employeeId` you enrolled, with a
`similarity` close to 1.0 for a genuine match. Then exercise the real seam with the backend test
suite:

```
mvn -f backend/pom.xml -q test -Dtest=CompreFaceFaceMatchProviderTest
```

(that test runs against an in-process loopback HTTP server, not this compose stack, so it passes
with or without CompreFace actually running - it is the fail-closed contract test, not an
integration smoke test against the real container.)

## Known limitations (see BIOMETRIC_DEVICE_GATE.md for the full writeup)

- No automated enrolment pipeline from `FaceTemplateService` into CompreFace - step 3 above is manual.
- An employee with no CompreFace subject and a genuine non-match both resolve to `MISMATCH`, never
  `TEMPLATE_MISSING` (CompreFace's response shape doesn't distinguish the two).
- CompreFace's own Postgres holds the enrolled face images in its own storage, outside
  `BiometricTemplateCrypto`'s encryption boundary - review this before any non-dev use.
