# Local Minivision Silent-Face-Anti-Spoofing sidecar (hrms.biometric.minivision.*)

Backs `MinivisionLivenessProvider` (the real `LivenessProvider` - off by default;
`UnavailableLivenessProvider` remains the fail-closed default). Local/dev use only.

There is no official Docker image or HTTP API for
[minivision-ai/Silent-Face-Anti-Spoofing](https://github.com/minivision-ai/Silent-Face-Anti-Spoofing) -
it is a raw inference script repo. This directory gives you:

1. The exact HTTP contract `MinivisionLivenessProvider` calls, so you can point the backend at
   **any** sidecar that implements it (this skeleton, your own, or a different anti-spoofing model
   entirely).
2. A skeleton FastAPI sidecar (`app/main.py`) with the model-loading and inference call left as a
   `TODO` for you to fill in from the upstream repo's `test.py` - **this repository does not download
   or bundle the model weights (`.pth` files) automatically, anywhere, by design.** You obtain them
   yourself from the upstream project (review its license first) and mount them in at runtime.

## Contract this backend expects

`POST {hrms.biometric.minivision.base-url}/v1/liveness/assess`, `multipart/form-data`:

| Field | Shape | Notes |
|---|---|---|
| `frames` | 1 or more file parts | JPEG/PNG stills, one burst, bounded by `hrms.biometric.minivision.min-frames`/`max-frames` |
| `challengeType` | form field (string) | `BLINK` / `HEAD_TURN` / `FOLLOW_DOT` - the cue sequence the mobile client was asked to perform |
| `sessionRef` | form field (string, UUID) | the same session/challenge identifier the device signature was verified against - for the sidecar's own correlation/audit, not re-verified by this backend |

Expected JSON response, `200 OK`:

```json
{ "live": true, "score": 0.97 }
```

- `live` (boolean) and `score` (number, 0.0-1.0) are both required - either missing, or any non-2xx
  status, a connection failure, a timeout, or malformed JSON, is treated as
  `LIVENESS_PROVIDER_UNAVAILABLE` (fail-closed) by `MinivisionLivenessProvider`, never as a pass.
- A `live=true` response is still denied (`LIVENESS_FAILED_NOT_LIVE`) if `score` is below
  `hrms.biometric.minivision.score-threshold` (default `0.90`).

## Filling in the skeleton

1. Clone `minivision-ai/Silent-Face-Anti-Spoofing` separately (not into this repo) and review its
   license.
2. Obtain the model weights it documents and place them under `docker/minivision/models/` on your
   machine (this path is gitignored - see the root `.gitignore`).
3. Edit `app/main.py`'s `TODO` block: load the model once at startup, and in `/v1/liveness/assess`
   run its anti-spoofing inference per frame (the upstream repo's `test.py` shows the preprocessing
   - face crop, resize, the FAS model's forward pass) and combine the per-frame scores (e.g. the
   minimum across the burst, so one spoofed frame cannot be masked by others) into the single
   `score` this contract returns.
4. Build and run:
   ```
   docker build -t hrms-minivision-sidecar docker/minivision
   docker run --rm -p 8001:8001 -v "$(pwd)/docker/minivision/models:/models:ro" hrms-minivision-sidecar
   ```

## Point the backend at it

```
HRMS_BIOMETRIC_MINIVISION_ENABLED=true
HRMS_BIOMETRIC_MINIVISION_BASE_URL=http://localhost:8001
HRMS_BIOMETRIC_MINIVISION_SCORE_THRESHOLD=0.90
```

## Verify

The fail-closed contract is covered without any sidecar at all (runs against an in-process loopback
server standing in for it):

```
mvn -f backend/pom.xml -q test -Dtest=MinivisionLivenessProviderTest
```

Once your sidecar is actually running with real weights, a direct smoke test:

```
curl -s -X POST "http://localhost:8001/v1/liveness/assess" \
  -F "frames=@/path/to/frame1.jpg" -F "frames=@/path/to/frame2.jpg" \
  -F "challengeType=BLINK" -F "sessionRef=$(uuidgen)" | jq .
```

## Production prerequisite still blocked

This sidecar pattern is a local development/testing aid for the LivenessProvider seam itself. It is
**not** a substitute for the mobile-capture and platform-attestation work still required before any
production rollout - see docs/security/BIOMETRIC_DEVICE_GATE.md's "Known follow-ups" section: no
native mobile app exists yet to actually produce the frame burst/attestation token this contract
and `AttestationProvider` expect, and Play Integrity/App Attest wiring is unstarted.
