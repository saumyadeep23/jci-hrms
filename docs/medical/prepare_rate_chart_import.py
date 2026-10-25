"""Extract source candidates, not approved entitlements. Requires pypdf.

Usage: python docs/medical/prepare_rate_chart_import.py --source-dir <folder>
Writes review CSV and a source manifest; never connects to a database.
"""
import argparse
import csv
import hashlib
import json
import re
from pathlib import Path
from pypdf import PdfReader

SOURCES = [
    'Approved Bed Charge Rate.pdf', 'Approved package charges.pdf',
    'Ayurvedic.pdf', 'Spectacles.pdf',
    'JCI Medical Book New Rate 2025 - Annex - A & B.pdf',
]


def prepare(source_dir, output):
    output.mkdir(parents=True, exist_ok=True)
    manifest, candidates = [], []
    for name in SOURCES:
        path = source_dir / name
        reader = PdfReader(path)
        texts = [page.extract_text() or '' for page in reader.pages]
        digest = hashlib.sha256(path.read_bytes()).hexdigest()
        manifest.append(dict(source_document=name, sha256=digest, pages=len(texts),
                             pages_requiring_visual_transcription=[
                                 i + 1 for i, text in enumerate(texts) if not text.strip()]))
        # The CMRI table uses numbered rows and a rupee amount at the end.
        # Consultation tables have two rate columns and need separate review.
        if not name.startswith('JCI Medical Book'):
            continue
        for page_no, text in enumerate(texts, 1):
            if page_no < 5:
                continue
            match = re.search(r'CODE\s+DESCRIPTION\s+RATE', text)
            if not match:
                continue
            table = text[match.end():]
            pattern = r'(?:^|\n)\s*(\d+)\s+(.+?)\s*₹\s*([\d,]+(?:\.\d{1,2})?)\s*(?=\n|$)'
            for row in re.finditer(pattern, table, re.S):
                serial, description, amount = row.groups()
                description = ' '.join(description.split())
                # Preserve identity by page/serial, not an invented clinical code.
                candidates.append(dict(
                    source_key=f'CMRI2025-P{page_no:02d}-R{int(serial):03d}',
                    source_document=name, source_sha256=digest,
                    source_page=page_no, source_row=serial,
                    source_description=description,
                    source_amount=amount.replace(',', ''),
                    review_status='PENDING_SOURCE_VERIFICATION',
                    category='', item_code='', grade_scale_id='', unit='',
                    effective_from='', effective_to='',
                    reimbursability_review='', reviewer_notes=''))
    if not candidates:
        raise ValueError('No source candidates extracted; inspect PDF layout before import')
    keys = [row['source_key'] for row in candidates]
    if len(keys) != len(set(keys)):
        raise ValueError('Duplicate page/row identities; manual review required')
    with (output / 'rate-chart-candidates.csv').open('w', newline='', encoding='utf-8-sig') as f:
        writer = csv.DictWriter(f, fieldnames=list(candidates[0]))
        writer.writeheader()
        writer.writerows(candidates)
    (output / 'source-manifest.json').write_text(
        json.dumps(dict(sources=manifest, candidate_count=len(candidates),
                        database_imported=False, active_rates_created=0), indent=2), encoding='utf-8')
    print(f'{len(candidates)} source candidates prepared; no database rows written.')


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('--source-dir', type=Path, required=True)
    parser.add_argument('--output', type=Path, default=Path('docs/medical/rate-import'))
    args = parser.parse_args()
    prepare(args.source_dir, args.output)
