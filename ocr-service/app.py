"""
MED-12B: self-hosted medical-document OCR service (PaddleOCR / PP-StructureV3 - selected per the
measured evaluation in docs/medical/MEDICAL_DOCUMENT_EXTRACTION_PROVIDER.md: the only one of the
three evaluated engines whose table/line-item extraction was measurably correct on printed
invoices, even though it is far heavier and slower than Tesseract/docTR).

Scope boundary (deliberately honored): this service turns pixels into structured
text/headers/table-rows and does the MINIMAL, documented header-synonym parsing needed to label
that structure (which column is "item", which text line is "invoice number"). It never decides
reimbursement category, never deduplicates across documents/claims, never applies any JCI policy -
all of that stays in the Java backend (MedicalClaimDraftGenerationService), exactly as designed.

Process model: one persistent spawned worker loads the pipeline once and handles
requests sequentially. Deadlines terminate/kill that worker and start a replacement.
The API process never initializes or forks native OCR thread pools. Worker rotation
bounds the number of requests processed before model reload.

Binds to 127.0.0.1 only (loopback) - see docker-compose.yml / README.md. No telemetry, no
external calls at request time (models are baked into the image at build time - see Dockerfile).
Never logs extracted text, image bytes, or request bodies - only request id, byte size, timing,
and status.
"""
import logging
import asyncio
import os
import tempfile
from worker import WarmWorker
import re
import time
import uuid
from typing import Optional

from fastapi import FastAPI, File, Form, HTTPException, UploadFile
from fastapi.responses import JSONResponse

logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(message)s")
log = logging.getLogger("medical-ocr-service")

SCHEMA_VERSION = 1
PROVIDER_CODE = "paddleocr_pp_structurev3"

MAX_BYTES = 20 * 1024 * 1024  # mirrors hrms.medical.extraction.max-bytes on the Java side
ALLOWED_CONTENT_TYPES = {"image/png", "image/jpeg", "application/pdf"}

app = FastAPI(title="Medical Document OCR Service", version=str(SCHEMA_VERSION))

_worker = WarmWorker(
    timeout=float(os.getenv("OCR_INFERENCE_TIMEOUT_SECONDS", "400")),
    startup_timeout=float(os.getenv("OCR_STARTUP_TIMEOUT_SECONDS", "300")),
    max_requests=int(os.getenv("OCR_MAX_REQUESTS_PER_WORKER", "20")),
)


@app.on_event("startup")
def start_worker() -> None:
    _worker.start_background()


@app.on_event("shutdown")
def stop_worker() -> None:
    _worker.close()


@app.get("/health")
async def health():
    status = _worker.health()
    status.update(provider_code=PROVIDER_CODE, schema_version=SCHEMA_VERSION)
    return JSONResponse(status_code=200 if status["status"] == "ok" else 503, content=status)


def _extract_bytes(body, suffix, first, last):
    # The processing thread owns the temporary file through completion, even if the
    # HTTP client disconnects. The worker is killed before timeout cleanup removes it.
    path = None
    try:
        with tempfile.NamedTemporaryFile(delete=False, suffix=suffix) as temporary:
            temporary.write(body)
            path = temporary.name
        return _worker.infer(path, first, last)
    finally:
        if path and os.path.exists(path):
            os.remove(path)


# ---- Minimal, documented header-synonym parsing - NOT a general-purpose invoice parser ----
# Validated only against this evaluation's synthetic fixtures (docs/medical/MEDICAL_DOCUMENT_EXTRACTION_PROVIDER.md).
# Real-world invoices use wildly different header wording/layouts; this must be re-validated
# against real (locally processed, never committed) samples before being trusted in production.

ITEM_HEADERS = {"item", "description", "particulars", "medicine", "test", "procedure"}
QTY_HEADERS = {"qty", "quantity", "no", "nos"}
UNIT_AMT_HEADERS = {"unit amt", "rate", "unit price", "mrp", "price"}
DISCOUNT_HEADERS = {"discount", "disc"}
NET_AMT_HEADERS = {"net amt", "net", "amount", "total"}

TABLE_ROW_RE = re.compile(r"<tr>(.*?)</tr>", re.IGNORECASE | re.DOTALL)
TABLE_CELL_RE = re.compile(r"<td>(.*?)</td>", re.IGNORECASE | re.DOTALL)
INVOICE_NO_RE = re.compile(r"invoice\s*no\.?\s*[:\-]?\s*([A-Za-z0-9\-/]+)", re.IGNORECASE)
DATE_RE = re.compile(r"date\s*[:\-]?\s*(\d{4}-\d{2}-\d{2})", re.IGNORECASE)
PATIENT_RE = re.compile(r"patient\s*[:\-]?\s*([A-Za-z0-9 ]+?)(?:\n|$)", re.IGNORECASE)
TOTAL_RE = re.compile(r"total\s*[:\-]?\s*([0-9]+(?:\.[0-9]+)?)", re.IGNORECASE)
AMOUNT_RE = re.compile(r"^[0-9]+(?:\.[0-9]+)?$")


def _clean_cell(cell: str) -> str:
    return re.sub(r"<[^>]+>", "", cell).strip()


def _classify_header(text: str) -> Optional[str]:
    t = text.strip().lower()
    if t in ITEM_HEADERS:
        return "item"
    if t in QTY_HEADERS:
        return "qty"
    if t in UNIT_AMT_HEADERS:
        return "unit_amt"
    if t in DISCOUNT_HEADERS:
        return "discount"
    if t in NET_AMT_HEADERS:
        return "net_amt"
    return None


def parse_markdown(markdown_text: str) -> dict:
    warnings: list[str] = []
    invoice_match = INVOICE_NO_RE.search(markdown_text)
    date_match = DATE_RE.search(markdown_text)
    patient_match = PATIENT_RE.search(markdown_text)
    total_match = TOTAL_RE.search(markdown_text)

    rows = TABLE_ROW_RE.findall(markdown_text)
    lines = []
    column_map: dict[int, str] = {}
    if rows:
        header_cells = [_clean_cell(c) for c in TABLE_CELL_RE.findall(rows[0])]
        for idx, cell in enumerate(header_cells):
            role = _classify_header(cell)
            if role:
                column_map[idx] = role
        if len(column_map) < 2:
            warnings.append("COULD_NOT_PARSE_TABLE_STRUCTURE")
        else:
            for row in rows[1:]:
                cells = [_clean_cell(c) for c in TABLE_CELL_RE.findall(row)]
                if not cells:
                    continue
                field = {}
                for idx, cell in enumerate(cells):
                    role = column_map.get(idx)
                    if role:
                        field[role] = cell
                item_name = field.get("item")
                net_amt_raw = field.get("net_amt")
                if not item_name or not net_amt_raw or not AMOUNT_RE.match(net_amt_raw.replace(",", "")):
                    continue  # never fabricate a missing required value - skip rather than guess.
                lines.append({
                    "itemName": item_name,
                    "quantity": field.get("qty") if field.get("qty") and AMOUNT_RE.match(field["qty"]) else None,
                    "unit": None,
                    "unitAmount": field.get("unit_amt") if field.get("unit_amt") and AMOUNT_RE.match(field["unit_amt"].replace(",", "")) else None,
                    "discountAmount": field.get("discount") if field.get("discount") and AMOUNT_RE.match(field["discount"].replace(",", "")) else None,
                    "taxAmount": None,
                    "netAmount": net_amt_raw.replace(",", ""),
                    "confidence": 0.75,  # PP-StructureV3 gives no per-cell score; a flat, conservative value.
                    "warningCodes": [],
                    "possibleDeposit": "deposit" in item_name.lower(),
                })
    else:
        warnings.append("NO_TABLE_DETECTED")

    return {
        "invoiceNumber": invoice_match.group(1) if invoice_match else None,
        "documentDate": date_match.group(1) if date_match else None,
        "patientNameOnDocument": patient_match.group(1).strip() if patient_match else None,
        "amount": total_match.group(1) if total_match else None,
        "lines": lines,
        "documentWarningCodes": warnings,
    }


@app.post("/extract")
async def extract(
    file: UploadFile = File(...),
    documentType: str = Form(...),
    pageStart: Optional[int] = Form(None),
    pageEnd: Optional[int] = Form(None),
):
    request_id = str(uuid.uuid4())
    # The supervisor handles loading/busy/dead states and recovery. Do not reject
    # solely on a stale readiness check, which would prevent recovery after an idle crash.
    if ((pageStart is not None and pageStart < 1) or (pageEnd is not None and pageEnd < 1)
            or (pageStart is not None and pageEnd is not None and pageEnd < pageStart)):
        raise HTTPException(status_code=422, detail="Invalid inclusive page range")
    if file.content_type not in ALLOWED_CONTENT_TYPES:
        raise HTTPException(status_code=415, detail=f"Unsupported content type: {file.content_type}")
    body = await file.read(MAX_BYTES + 1)
    if len(body) > MAX_BYTES:
        return JSONResponse(status_code=413, content={"available": False, "reasonCode": "FILE_TOO_LARGE_FOR_EXTRACTION"})

    log.info("extract request_id=%s bytes=%d documentType=%s", request_id, len(body), documentType)
    t0 = time.time()
    suffix = ".pdf" if file.content_type == "application/pdf" else ".png"
    result = await asyncio.to_thread(_extract_bytes, body, suffix, pageStart, pageEnd)
    ok, markdown_texts = result.ok, result.texts

    elapsed = time.time() - t0
    log.info("extract request_id=%s completed ok=%s reason=%s elapsed=%.1fs", request_id, ok, result.reason, elapsed)

    if not ok or not markdown_texts:
        return {"available": False, "reasonCode": result.reason or "NO_TEXT_EXTRACTED", "providerCode": PROVIDER_CODE,
                "providerVersion": result.version}

    parsed = parse_markdown("\n\n".join(markdown_texts))
    return {
        "available": True,
        "providerCode": PROVIDER_CODE,
        "providerVersion": result.version,
        "reasonCode": None,
        "providerName": None,  # header provider/issuer name parsing is not yet reliable enough to report - left null, never guessed.
        "documentDate": parsed["documentDate"],
        "invoiceNumber": parsed["invoiceNumber"],
        "amount": parsed["amount"],
        "overallConfidence": 0.75 if parsed["lines"] else 0.3,
        "patientNameOnDocument": parsed["patientNameOnDocument"],
        "treatmentInfo": None,
        "documentWarningCodes": parsed["documentWarningCodes"],
        "lines": parsed["lines"],
    }
