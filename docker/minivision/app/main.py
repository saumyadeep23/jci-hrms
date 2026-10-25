"""
Skeleton HTTP sidecar implementing the contract MinivisionLivenessProvider calls
(POST /v1/liveness/assess - see ../README.md for the exact request/response shape).

This file intentionally does NOT load or download any model weights on its own - fill in the
TODO block below with the Minivision Silent-Face-Anti-Spoofing inference call once you've obtained
the weights yourself (see ../README.md). Until you do, this returns HTTP 503, which
MinivisionLivenessProvider correctly treats as LIVENESS_PROVIDER_UNAVAILABLE (fail-closed) - this
sidecar does not accidentally become a "the model is always live" stub.
"""

from fastapi import FastAPI, File, Form, UploadFile, HTTPException
from pydantic import BaseModel
from typing import List

app = FastAPI(title="hrms-minivision-sidecar")

MODEL = None  # TODO: load the Silent-Face-Anti-Spoofing model(s) once at startup, from /models.


class LivenessResponse(BaseModel):
    live: bool
    score: float


@app.post("/v1/liveness/assess", response_model=LivenessResponse)
async def assess(
    frames: List[UploadFile] = File(...),
    challengeType: str = Form(...),
    sessionRef: str = Form(...),
):
    if MODEL is None:
        # Fail closed, loudly, rather than silently returning a fabricated passing score.
        raise HTTPException(status_code=503, detail="Model not loaded - see docker/minivision/README.md")

    # TODO: for each frame in `frames`, decode the image bytes, run the upstream repo's face-crop +
    # anti-spoofing forward pass (see its test.py), and combine per-frame scores conservatively
    # (e.g. the MINIMUM across the burst - one spoofed frame should not be maskable by the others).
    # `challengeType`/`sessionRef` are provided for your own audit/correlation logging only; this
    # sidecar is not expected to re-verify the device signature (the Java backend already did that).
    raise HTTPException(status_code=503, detail="Inference not implemented - fill in app/main.py")


@app.get("/healthz")
async def healthz():
    return {"status": "ok", "model_loaded": MODEL is not None}
