-- User-authorized import: employee 2827 / Bitan Biswas; undated charts 2026-10-01.
-- Run only after import-four-charts.sql and the confirmed-date update.
-- Creates PENDING_REVIEW masters, never approves or activates them.
BEGIN;
DO $$ BEGIN
 IF (SELECT count(*) FROM employees WHERE employee_code='2827' AND upper(full_name)='BITAN BISWAS')<>1
 THEN RAISE EXCEPTION 'Maker employee 2827 / BITAN BISWAS could not be uniquely verified'; END IF;
 IF EXISTS(SELECT 1 FROM medical_rate_import.chart_entries WHERE effective_from IS NULL)
 THEN RAISE EXCEPTION 'Source effective dates missing'; END IF;
END $$;
CREATE TABLE IF NOT EXISTS medical_rate_import.master_links (
 chart_entry_id BIGINT NOT NULL REFERENCES medical_rate_import.chart_entries(id),
 grade_key TEXT NOT NULL, master_id BIGINT NOT NULL UNIQUE REFERENCES medical_rate_masters(id),
 linked_at TIMESTAMPTZ NOT NULL DEFAULT now(), PRIMARY KEY(chart_entry_id,grade_key));
CREATE TEMP TABLE medical_pending_import ON COMMIT DROP AS
SELECT c.id AS chart_entry_id,coalesce(g.scale_code,'ALL_OR_UNRESOLVED') AS grade_key,
 g.id AS grade_scale_id,s.filename,c.source_page,c.source_row,c.description,c.amount,c.unit,c.scope,
 c.effective_from,c.recurrence_months,c.notes,
 CASE WHEN c.suggested_category<>'UNMAPPED' THEN c.suggested_category
      WHEN c.source_page=35 THEN 'PACKAGE'
      WHEN c.source_page BETWEEN 10 AND 50 AND c.source_page<>42 THEN 'INVESTIGATION'
      ELSE 'PROCEDURE' END AS category,
 'SRC-'||substring(s.sha256,1,8)||'-P'||c.source_page||'-'||regexp_replace(c.source_row,'[^A-Za-z0-9_-]','','g') AS item_code
FROM medical_rate_import.chart_entries c
JOIN medical_rate_import.source_documents s ON s.id=c.source_id
LEFT JOIN grade_scale_master g ON g.is_active AND (
 (c.scope='S1 to S2' AND g.scale_code IN ('S1','S2')) OR
 (c.scope='S3 to S5' AND g.scale_code IN ('S3','S4','S5')) OR
 (c.scope='E3 to E4' AND g.scale_code IN ('E3','E4')) OR
 (c.scope='E5 to E7' AND g.scale_code IN ('E5','E6','E7')) OR
 (c.scope IN ('MD / Directors','DIRECTORS') AND g.is_board_level) OR
 (c.scope='OTHERS' AND NOT g.is_board_level))
WHERE NOT EXISTS(SELECT 1 FROM medical_rate_import.master_links l
 WHERE l.chart_entry_id=c.id AND l.grade_key=coalesce(g.scale_code,'ALL_OR_UNRESOLVED'));
DO $$ BEGIN
 IF EXISTS(SELECT 1 FROM medical_pending_import WHERE length(description)>200 OR length(item_code)>60)
 THEN RAISE EXCEPTION 'Source text exceeds master field limits; reconcile rather than truncate'; END IF;
END $$;
ALTER TABLE medical_pending_import ADD COLUMN allocated_master_id BIGINT;
UPDATE medical_pending_import SET allocated_master_id=nextval(pg_get_serial_sequence('medical_rate_masters','id'));
INSERT INTO medical_rate_masters (
 id,category,item_code,item_name,grade_scale_id,unit,rate_amount,recurrence_months,
 conditions,provider_conditions,source_document,source_page,amendment_reference,effective_from,
 status,version,submitted_by,submitted_at,created_at,updated_at)
SELECT allocated_master_id,category,item_code,description,grade_scale_id,
 coalesce(unit,'UNVERIFIED'),amount,recurrence_months,
 left(concat_ws(' ',
 'SOURCE IMPORT - PENDING CHECKER REVIEW. Do not approve until unit, category, grade scope, exclusions and duplicate-source precedence are verified.',
 CASE WHEN scope IS NOT NULL THEN 'Source scope: '||scope||'.' END,
 CASE WHEN scope='S6 to E2' THEN 'UNRESOLVED: source third grade label is obscured; do not apply to all grades. Confirm E0/S6 reading against original.' END,
 notes),1000),
 CASE WHEN filename LIKE 'JCI Medical Book%' THEN 'CMRI schedule used as source ceiling reference, not proof that every listed charge is reimbursable.'
      ELSE 'Verify source applicability and any superseding amendments before approval.' END,
 filename,source_page::text,
 'source-entry:'||chart_entry_id||'; grade:'||grade_key||'; user-requested import 2026-10-24',
 effective_from,'PENDING_REVIEW',
 coalesce((SELECT max(m.version) FROM medical_rate_masters m WHERE m.category=p.category AND m.item_code=p.item_code),0)
 +row_number() OVER(PARTITION BY category,item_code ORDER BY grade_key),
 (SELECT id FROM employees WHERE employee_code='2827'),now(),now(),now()
FROM medical_pending_import p;
INSERT INTO medical_rate_import.master_links(chart_entry_id,grade_key,master_id)
SELECT chart_entry_id,grade_key,allocated_master_id FROM medical_pending_import;
DO $$ BEGIN
 IF EXISTS(SELECT 1 FROM medical_rate_import.master_links l JOIN medical_rate_masters m ON m.id=l.master_id
 WHERE m.status<>'PENDING_REVIEW')
 THEN RAISE EXCEPTION 'Unexpected activation/state change; manual reconciliation required'; END IF;
END $$;
COMMIT;
SELECT s.filename,count(*) AS pending_master_rows FROM medical_rate_import.master_links l
 JOIN medical_rate_import.chart_entries c ON c.id=l.chart_entry_id
 JOIN medical_rate_import.source_documents s ON s.id=c.source_id
 GROUP BY s.filename ORDER BY s.filename;
