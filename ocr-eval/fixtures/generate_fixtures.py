"""Synthetic printed-invoice fixture generator for the MED-12B OCR evaluation.

Scratch evaluation tool, not product code. Generates PNG images of plausible printed
medical invoices with KNOWN ground truth (stored alongside as JSON), so OCR accuracy can be
scored exactly rather than eyeballed. No real patient data of any kind.
"""
import json
import os
from PIL import Image, ImageDraw, ImageFont

OUT_DIR = os.path.dirname(os.path.abspath(__file__))


def _font(size):
    for path in (
        "/usr/share/fonts/truetype/dejavu/DejaVuSansMono.ttf",
        "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf",
    ):
        if os.path.exists(path):
            return ImageFont.truetype(path, size)
    return ImageFont.load_default()


def render_invoice(name, header, lines, total):
    width, height = 1000, 700
    img = Image.new("RGB", (width, height), "white")
    draw = ImageDraw.Draw(img)
    f_title = _font(28)
    f_body = _font(20)

    y = 30
    draw.text((40, y), header["title"], fill="black", font=f_title)
    y += 50
    for label, value in header["fields"].items():
        draw.text((40, y), f"{label}: {value}", fill="black", font=f_body)
        y += 32

    y += 20
    draw.line((40, y, width - 40, y), fill="black", width=2)
    y += 15
    col_x = [40, 420, 560, 680, 800]
    headers = ["Item", "Qty", "Unit Amt", "Discount", "Net Amt"]
    for x, h in zip(col_x, headers):
        draw.text((x, y), h, fill="black", font=f_body)
    y += 30
    draw.line((40, y, width - 40, y), fill="black", width=1)
    y += 10

    for line in lines:
        values = [line["item"], str(line["qty"]), f"{line['unit_amt']:.2f}",
                  f"{line['discount']:.2f}", f"{line['net']:.2f}"]
        for x, v in zip(col_x, values):
            draw.text((x, y), v, fill="black", font=f_body)
        y += 32

    y += 10
    draw.line((40, y, width - 40, y), fill="black", width=2)
    y += 20
    draw.text((col_x[-1] - 40, y), f"Total: {total:.2f}", fill="black", font=f_body)

    img.save(os.path.join(OUT_DIR, f"{name}.png"))
    return {
        "image": f"{name}.png",
        "header": header,
        "lines": lines,
        "total": total,
    }


FIXTURES = []

FIXTURES.append(render_invoice(
    "pharmacy_invoice_01",
    {"title": "CITY PHARMACY", "fields": {
        "Invoice No": "PH-10245", "Date": "2026-03-04", "Patient": "SYNTHETIC PATIENT A"}},
    [
        {"item": "PARACETAMOL 500MG", "qty": 2, "unit_amt": 30.00, "discount": 0.00, "net": 60.00},
        {"item": "AMOXICILLIN 250MG", "qty": 1, "unit_amt": 85.00, "discount": 5.00, "net": 80.00},
        {"item": "ORS SACHET", "qty": 3, "unit_amt": 15.00, "discount": 0.00, "net": 45.00},
    ],
    185.00,
))

FIXTURES.append(render_invoice(
    "diagnostic_invoice_01",
    {"title": "SYNTHETIC DIAGNOSTIC LAB", "fields": {
        "Invoice No": "DL-88123", "Date": "2026-03-05", "Patient": "SYNTHETIC PATIENT B"}},
    [
        {"item": "CBC COMPLETE BLOOD COUNT", "qty": 1, "unit_amt": 400.00, "discount": 0.00, "net": 400.00},
        {"item": "LIPID PROFILE", "qty": 1, "unit_amt": 650.00, "discount": 50.00, "net": 600.00},
    ],
    1000.00,
))

FIXTURES.append(render_invoice(
    "hospital_bill_01",
    {"title": "SYNTHETIC GENERAL HOSPITAL", "fields": {
        "Invoice No": "HB-55019", "Date": "2026-03-10", "Patient": "SYNTHETIC PATIENT C"}},
    [
        {"item": "ROOM RENT GENERAL WARD (2 DAYS)", "qty": 2, "unit_amt": 1200.00, "discount": 0.00, "net": 2400.00},
        {"item": "NURSING CHARGES", "qty": 2, "unit_amt": 300.00, "discount": 0.00, "net": 600.00},
        {"item": "ADVANCE DEPOSIT", "qty": 1, "unit_amt": 5000.00, "discount": 0.00, "net": 5000.00},
    ],
    8000.00,
))

# Deliberate arithmetic-discrepancy fixture: printed total does NOT equal sum of lines.
FIXTURES.append(render_invoice(
    "pharmacy_invoice_mismatch_01",
    {"title": "CITY PHARMACY", "fields": {
        "Invoice No": "PH-10399", "Date": "2026-03-12", "Patient": "SYNTHETIC PATIENT A"}},
    [
        {"item": "COUGH SYRUP 100ML", "qty": 1, "unit_amt": 120.00, "discount": 0.00, "net": 120.00},
        {"item": "VITAMIN D3 TABS", "qty": 1, "unit_amt": 90.00, "discount": 0.00, "net": 90.00},
    ],
    230.00,  # sum of lines is 210.00 -> intentional 20.00 discrepancy
))

with open(os.path.join(OUT_DIR, "ground_truth.json"), "w") as f:
    json.dump(FIXTURES, f, indent=2)

print(f"Generated {len(FIXTURES)} synthetic fixtures in {OUT_DIR}")
