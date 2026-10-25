"""Build an idempotent PostgreSQL source-catalogue import, without activating rates.

Source staging deliberately allows unknown effective dates and grade mappings.
Application masters require a real maker, validated mappings and effective dates.
"""
import argparse
import csv
import hashlib
import json
from collections import Counter
from decimal import Decimal
from pathlib import Path
from pypdf import PdfReader

CMRI = 'JCI Medical Book New Rate 2025 - Annex - A & B.pdf'
BED = 'Approved Bed Charge Rate.pdf'
PACKAGE = 'Approved package charges.pdf'
SPECTACLES = 'Spectacles.pdf'
ROWS = []


def add(source, page, key, description, amount, category, unit=None, scope=None,
        effective=None, recurrence=None, notes=None):
    ROWS.append(dict(source_document=source, source_page=page, source_row=key,
                     description=description, amount=str(Decimal(str(amount))),
                     suggested_category=category, unit=unit, scope=scope,
                     effective_from=effective, recurrence_months=recurrence,
                     notes=notes, review_status='PENDING_REVIEW'))


def packages(page, prefix, rows):
    for i, (name, value) in enumerate(rows, 1):
        add(PACKAGE, page, f'{prefix}-{i:03}', name, value, 'PACKAGE', 'PER_PACKAGE',
            notes='Visually transcribed; confirm date, inclusions/exclusions and overlapping repeated entries before promotion.')


def prepare_curated():
    qualifications = [
        ('L.M.F / R.M.P / L.D.S / D.H.M.S etc.', 200, 300),
        ('M.B.B.S / B.D.S / D.M.S / B.H.M.S etc. (General Physicians)', 400, 600),
        ('Diploma holders with MBBS degree', 600, 800),
        ('Postgraduate degree holder / recognized Homoeopathy College Principal or Professor / Presidency Surgeon', 800, 1000),
        ('M.Sc Clinical Psychology / M.Phil / M.OPTOM / PH.D / MCOUD', 1000, 1000),
        ('MRCP / FRCP / FRCS / FRCOG / M.CH / DM / MRC / FAGE / FAAD / MRCOG / MRCS', 1200, 1200),
    ]
    for i, (name, chamber, residence) in enumerate(qualifications, 1):
        for kind, amount in [('CHAMBER', chamber), ('RESIDENCE', residence)]:
            add(CMRI, 3, f'CONS-{i}-{kind}', name, amount, 'CONSULTATION', 'PER_VISIT', kind,
                notes='Qualification category transcribed from 2025 Annexure A; applicability and effective date unconfirmed.')
    # Preserve both overlapping schedules as separate source evidence.
    for i, (name, chamber, residence) in enumerate([qualifications[0], qualifications[1], qualifications[2], qualifications[3], qualifications[5]], 1):
        for kind, amount in [('CHAMBER', chamber), ('RESIDENCE', residence)]:
            add(BED, 1, f'PRINT-CONS-{i}-{kind}', name, amount, 'CONSULTATION', 'PER_VISIT', kind,
                notes='Printed consultation table; handwritten amendments retained separately in source PDF.')
    headers = [('ROOM', 'Permissible room accommodation', 'PER_DAY'),
               ('ICCU', 'ICCU / ICU / ICIU / ICU(N)', None),
               ('HDU', 'HDU / NICU / PICU', None),
               ('OT', 'OT charges', None), ('ANAESTHETIST', 'Anaesthetist fees', None),
               ('SURGEON', "Surgeon fees / operation charges", None),
               ('PAEDIATRIC', 'Paediatric HDU / SCBU / neonatal isolation', None)]
    grades = [('S1 to S2', [2500, 8000, 5000, 6700, 2500, 9600, 3000]),
              ('S3 to S5', [3000, 8000, 5000, 11000, 4000, 15600, 3000]),
              ('S6 to E2', [5000, 8000, 5000, 16500, 6000, 23400, 3000]),
              ('E3 to E4', [7500, 8000, 5000, 20000, 7400, 28600, 3000]),
              ('E5 to E7', [9000, 8000, 5000, 30000, 11000, 42900, 3000]),
              ('MD / Directors', [12000, 8000, 5000, 38000, 14000, 55200, 3000])]
    for index, (grade, values) in enumerate(grades, 1):
        for (code, name, unit), value in zip(headers, values):
            add(BED, 1, f'GRADE-{index}-{code}', name, value,
                'ACCOMMODATION' if code in ('ROOM', 'ICCU', 'HDU', 'PAEDIATRIC') else 'PROCEDURE', unit, grade,
                notes='Grade text requires HRMS mapping. Daily basis explicitly printed only for room accommodation; verify other units. Last-row left edge clipped in scan.')
    packages(2, 'CATARACT', [
        ('ECCE/ICCE (without IOL)',2500),('ECCE + IOL (Foreign Lens)',5000),('ECCE + IOL (Indian Lens)',3000),
        ('Phaco + Foldable Multifocal IOL (ReStor)',53000),('Phaco + Foldable (MCCS Acrysof IQ or B&L MIL)',30000),
        ('Phaco + Foldable (Acrysof Toric)',30000),('Phaco + Foldable (Acrysof IQ + Viscoat)',27000),
        ('Phaco + Foldable (Acrysof Single Piece)',17000),('Phaco + IOL (Zeiss, Akreeos, Acrysof Multipiece)',14000),
        ('Phaco + IOL (Indian foldable Lens)',9000),('Phaco + IOL (Rigid non-foldable lens)',7000),
        ('Phaco + PCIOL (RE) LA',17000),('Secondary AC/PC IOL',6000),('SICS IOL (Foreign Lens)',5500)])
    packages(2, 'CORNEA', [('ASP (excl BCL)',700),('AMT',3000),('BCL',800),('Cornea Rupture Repair (Major)',5000),
        ('Ocular Surface reconstruction',3000),('Pterygium + Autograft',2500),('PK/LK',10000),
        ('PK + IOL Exchange/Implantation (PMMA)',12000),('Tissue Adhesive (excl BCL)',600)])
    packages(2, 'GLAUCOMA', [('Bleb revision',2000),('Trabeculectomy',8000),('Valve implant',22000)])
    packages(2, 'OCULOPLASTY', [('AMG',5000),('Blepharophimosis correction',12100),('Blepharoplasty',9000),
        ('Browplasty',8500),('Bone Marrow biopsy',500),('Bone Marrow biopsy + CSF tap',600),
        ('Botax (Therapeutic) 5',1250),('Botox 5',2250),('Cartilage Graft',7000),('Chalazion I & C',600),
        ('Canalicular repair with bicanalicular stent',5500),('Canalicular repair with minimonka',9000),
        ('Conjunctival tumor excision + Edge/base cryo',5000),('Conjunctival tumor excision + Edge/base cryo + AMG',8000),
        ('Conjunctival tumor Excision',4000)])
    packages(3, 'OCULOPLASTY-CONT', [('Conjunctival tumor excision + AMG',6000),('Canalicular curettage',2000),
        ('DCR',9000),('DCT Canalicular',9000),('DCT',3500),('DCT + Fistulectomy',5000),('Dermis Fat Graft (DFG)',12000),
        ('Ectropion Correction (KZ Procedure)',5500),('Ethanolamine oleate sclerotherapy',4000),('Evisceration + Implant',7000),
        ('Excision / incision biopsy (30 min)',5000),('Excision Biopsy (> 2 hrs.)',15000),('Extended enucleation + Implant',10000),
        ('Enucleation + implant',7000),('Enucleation + Porous implant',10000),('Evisceration',4000),('Fasanella Servat Procedure',9000),
        ('Flap reconstruction',9000),('FNAC',1000),('Fornix forming sutures (FFS)',3000),('Fistulectomy',6000),
        ('Gold weight implant',9000),('Hard palate graft',6500),('IV Methylprednisolone (excluding medicines, for 3 or less doses)',500),
        ('Incision & drainage',600),('Lid Repair Direct (Large)',5500),('Large (flap/graft reconstruction)',16500),
        ('Lateral Canthoplasty',2500),('Lid crease formation',3500),('Lower lid spacer',3500),('LPS recession',5500),
        ('LPS resection',9000),('LTS',3500),('Lid repair Medium (direct closure)',8800),('Med canthoplasty (C-U Plasty)',3500),
        ('Med conjunctivoplasty',2500),('Medial canthal tendon plication',3500),('Medial canthoplasty (medial canthus reformation)',5500),
        ('Mucus membrane graft',6500),('Orbitotomy',20000),('Orbitotomy (multiple wall)',25000),('Orbital Decompression',20000),
        ('Orbital Exenteration',14000),('Orbital Fat decompression',10000),('Orbital floor augmentation with Porex wedge',12000),
        ('Orbit incision & Drainage (I&D)',3000),('Punctoplasty (one eye)',1500),('Periocular chemotherapy',1000)])
    packages(4, 'OCULOPLASTY-REPEATED', [('Orbit incision & Drainage (I&D)',3000),('Secondary silicone implant',5000),
        ('Socket Reconstruction',6000),('Socket Reconstruction + MMG',7500),('Enucleation + implant',7000),
        ('Enucleation + Porous implant',10000),('Evisceration',4000),('AMG',5000),('Conjunctival tumor excision + Edge/base cryo',5000),
        ('Conjunctival tumor excision + Edge/base cryo + AMG',8000),('Symblepharo release',2000),('Symblepharo release + AMG',5000),
        ('Bone Marrow biopsy',500),('Bone Marrow biopsy + CSF tap',600),('Conjunctival tumor Excision',4000),
        ('Conjunctival tumor excision + AMG',6000),('IV Methylprednisolone (excluding medicines, for 3 or less doses)',500),
        ('Botox (Therapeutic) 5',1250),('Botox 5',2250)])
    cardiac = [('Coronary Angiography',36500,27000),('Peripheral Angioplasty',128000,94500),('Coronary Angioplasty',138000,110500),
        ('Valvuloplasty',117500,91000),('Permanent Pacemaker - Single Chamber',52000,41500),
        ('Permanent Pacemaker - Double Chamber',60000,49000),('Biventricular Pacing',126500,107500),
        ('ICD Implantation',121000,103500),('SNRT',26000,20000),('Mini EP Study/His Bundle',33000,24000),
        ('Full EP Study',51500,38000),('F.EP with RF Ablation',89500,68500),('Cardiac + Renal Plasty',202000,149500),
        ('ICD + Bio-Vent',164500,147750),('ASD / VSD Device Closure',143500,107500),('PDA Device Closure',86000,65000),
        ('Coil embolization',44500,34000),('Rotablation',138500,102500),('SNRT',143000,115500),
        ('Coronary Angioplasty + Angio Same Sitting',156250,124000),
        ('Coronary Angioplasty (Multi Vessel) + Angio Same Sitting',161250,129000),
        ('Angio Procedure',7500,7500),('Other Procedure',15000,15000)]
    for i, (name, directors, others) in enumerate(cardiac, 1):
        for scope, amount in [('DIRECTORS',directors),('OTHERS',others)]:
            add(PACKAGE,5,f'CARDIAC-{i:02}-{scope}',name,amount,'PACKAGE','PER_PACKAGE',scope,
                notes='Source has repeated SNRT with different amounts and skips printed serial 20. Preserve both; review before promotion. Grade/authority mapping unconfirmed.')
    add(SPECTACLES,1,'SPECTACLES-2022','Spectacles ceiling',3000,'SPECTACLES','PER_BENEFIT',
        effective='2022-11-16',recurrence=24,
        notes='Circular 27 December 2022, JCI/HO/Pers/Cir/2022-23/Dec-4. Bills generated on/after 16 November 2022; once every two years. Recurrence anchoring requires policy review.')


DDL = '''BEGIN;
CREATE SCHEMA IF NOT EXISTS medical_rate_import;
CREATE TABLE IF NOT EXISTS medical_rate_import.source_documents (
 id BIGSERIAL PRIMARY KEY, filename TEXT NOT NULL, sha256 CHAR(64) NOT NULL UNIQUE,
 page_count INTEGER NOT NULL, original_pdf BYTEA NOT NULL, page_text JSONB NOT NULL,
 imported_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 imported_via TEXT NOT NULL DEFAULT 'Codex: user-requested four-chart source import 2026-10-24');
CREATE TABLE IF NOT EXISTS medical_rate_import.chart_entries (
 id BIGSERIAL PRIMARY KEY, source_id BIGINT NOT NULL REFERENCES medical_rate_import.source_documents(id),
 source_page INTEGER NOT NULL, source_row TEXT NOT NULL, description TEXT NOT NULL,
 amount NUMERIC(12,2) NOT NULL CHECK(amount>=0), suggested_category TEXT NOT NULL,
 unit TEXT, scope TEXT, effective_from DATE, recurrence_months INTEGER,
 notes TEXT, review_status TEXT NOT NULL DEFAULT 'PENDING_REVIEW'
 CHECK(review_status IN ('PENDING_REVIEW','VERIFIED','REJECTED','PROMOTED')),
 imported_at TIMESTAMPTZ NOT NULL DEFAULT now(), UNIQUE(source_id,source_page,source_row));
COMMENT ON SCHEMA medical_rate_import IS 'Source staging only: NOT active application eligibility rates; promotion requires verified dates, mappings and real maker/checker identities.';
CREATE TEMP TABLE medical_rate_import_input (source_sha256 TEXT, entry JSONB) ON COMMIT DROP;
'''


def quote(text):
    return "'" + str(text).replace("'", "''") + "'"


def main():
    parser=argparse.ArgumentParser()
    parser.add_argument('--source-dir',type=Path,required=True)
    parser.add_argument('--output',type=Path,default=Path('docs/medical/rate-import'))
    args=parser.parse_args()
    args.output.mkdir(parents=True,exist_ok=True)
    source_info={}
    sql=[DDL]
    for name in [BED,PACKAGE,SPECTACLES,CMRI]:
        data=(args.source_dir/name).read_bytes()
        digest=hashlib.sha256(data).hexdigest()
        pages=[p.extract_text() or '' for p in PdfReader(args.source_dir/name).pages]
        source_info[name]=dict(sha256=digest,pages=len(pages))
        sql.append('INSERT INTO medical_rate_import.source_documents(filename,sha256,page_count,original_pdf,page_text) VALUES ('+
                   ','.join([quote(name),quote(digest),str(len(pages)),"decode("+quote(data.hex())+",'hex')",quote(json.dumps(pages,ensure_ascii=False))+'::jsonb'])+
                   ') ON CONFLICT (sha256) DO NOTHING;\n')
    prepare_curated()
    with (args.output/'rate-chart-candidates.csv').open(encoding='utf-8-sig') as f:
        for row in csv.DictReader(f):
            if row['source_document']!=CMRI or row['source_sha256']!=source_info[CMRI]['sha256']:
                raise ValueError('Source hash mismatch; regenerate extracted candidates')
            add(CMRI,int(row['source_page']),row['source_key'],row['source_description'],row['source_amount'],
                'UNMAPPED',notes='Text-extracted source charge; clinical category, unit, date and reimbursability unverified. Includes hospital charges not automatically reimbursable.')
    for row in ROWS:
        if row['effective_from'] is None:
            row['effective_from'] = '2026-10-01'
            row['notes'] = (row['notes'] or '') + ' Undated chart effective date confirmed by user: 1 October 2026.'
        sql.append('INSERT INTO medical_rate_import_input VALUES ('+quote(source_info[row['source_document']]['sha256'])+','+
                   quote(json.dumps(row,ensure_ascii=False))+'::jsonb);\n')
    sql.append('''INSERT INTO medical_rate_import.chart_entries
 (source_id,source_page,source_row,description,amount,suggested_category,unit,scope,effective_from,recurrence_months,notes,review_status)
 SELECT s.id,(e->>'source_page')::integer,e->>'source_row',e->>'description',(e->>'amount')::numeric,
 e->>'suggested_category',e->>'unit',e->>'scope',(e->>'effective_from')::date,
 (e->>'recurrence_months')::integer,e->>'notes',e->>'review_status'
 FROM medical_rate_import_input i JOIN medical_rate_import.source_documents s ON s.sha256=i.source_sha256
 CROSS JOIN LATERAL (SELECT i.entry AS e) j
 ON CONFLICT(source_id,source_page,source_row) DO NOTHING;
DO $$ BEGIN
 IF EXISTS(SELECT 1 FROM medical_rate_import_input i
 JOIN medical_rate_import.source_documents s ON s.sha256=i.source_sha256
 LEFT JOIN medical_rate_import.chart_entries c ON c.source_id=s.id
 AND c.source_page=(i.entry->>'source_page')::integer AND c.source_row=i.entry->>'source_row'
 WHERE c.id IS NULL OR c.description IS DISTINCT FROM i.entry->>'description'
 OR c.amount IS DISTINCT FROM (i.entry->>'amount')::numeric)
 THEN RAISE EXCEPTION 'Import reconciliation failed'; END IF;
END $$;
COMMIT;
SELECT s.filename, count(c.id) AS imported_rows FROM medical_rate_import.source_documents s
 LEFT JOIN medical_rate_import.chart_entries c ON c.source_id=s.id GROUP BY s.filename ORDER BY s.filename;
''')
    (args.output/'import-four-charts.sql').write_text(''.join(sql),encoding='utf-8')
    (args.output/'four-chart-entries.json').write_text(json.dumps(ROWS,ensure_ascii=False,indent=2),encoding='utf-8')
    report=dict(sources=source_info,counts=dict(Counter(r['source_document'] for r in ROWS)),total=len(ROWS),
                target='local jcihrms / medical_rate_import',application_masters_created=0,
                pending='Verified mappings and genuine submitting employee required for promotion. User confirmed 2026-10-01 for undated charts; spectacles retains printed 2022-11-16.')
    (args.output/'four-chart-import-plan.json').write_text(json.dumps(report,indent=2),encoding='utf-8')
    print(json.dumps(report,indent=2))


if __name__=='__main__':
    main()
