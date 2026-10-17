-- Board-level nomenclature only. IDs, cadre, hierarchy, pay and historic audit
-- evidence remain unchanged. Fractional version isolates this change from V174 LTC.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM grade_scale_master WHERE scale_code IN ('BLC-D', 'BLC-C'))
       AND EXISTS (SELECT 1 FROM grade_scale_master WHERE scale_code IN ('E8', 'E9')) THEN
        RAISE EXCEPTION 'Conflicting board grade codes require reconciliation before rename';
    END IF;
END $$;

-- Defer existing code-based NO ACTION foreign keys only during this transaction.
-- Keep a temporary catalogue so original non-deferrability is restored afterwards.
CREATE TEMP TABLE board_grade_deferred_fks ON COMMIT DROP AS
SELECT conrelid, conname FROM pg_constraint
WHERE confrelid = 'grade_scale_master'::regclass AND contype = 'f'
  AND NOT condeferrable AND confupdtype = 'a'
  AND confkey = ARRAY[(SELECT attnum FROM pg_attribute WHERE attrelid='grade_scale_master'::regclass AND attname='scale_code')]::smallint[];
DO $$ DECLARE fk record; BEGIN
    FOR fk IN SELECT * FROM board_grade_deferred_fks LOOP
        EXECUTE format('ALTER TABLE %s ALTER CONSTRAINT %I DEFERRABLE INITIALLY DEFERRED', fk.conrelid::regclass, fk.conname);
    END LOOP;
END $$;

UPDATE pay_scale_master SET grade = CASE grade WHEN 'E8' THEN 'BLC-D' ELSE 'BLC-C' END
WHERE grade IN ('E8', 'E9');
UPDATE grade_scale_master SET scale_code = CASE scale_code WHEN 'E8' THEN 'BLC-D' ELSE 'BLC-C' END
WHERE scale_code IN ('E8', 'E9');
UPDATE designations SET scale_grade = CASE scale_grade WHEN 'E8' THEN 'BLC-D' ELSE 'BLC-C' END
WHERE scale_grade IN ('E8', 'E9');
UPDATE designations SET scale_code = CASE scale_code WHEN 'E8' THEN 'BLC-D' ELSE 'BLC-C' END
WHERE scale_code IN ('E8', 'E9');
UPDATE designations SET grade = CASE grade WHEN 'E8' THEN 'BLC-D' ELSE 'BLC-C' END
WHERE grade IN ('E8', 'E9');
UPDATE employee_employment_categories SET scale_code = CASE scale_code WHEN 'E8' THEN 'BLC-D' ELSE 'BLC-C' END
WHERE scale_code IN ('E8', 'E9');
UPDATE regular_pay_fixations SET scale_code = CASE scale_code WHEN 'E8' THEN 'BLC-D' ELSE 'BLC-C' END
WHERE scale_code IN ('E8', 'E9');
UPDATE contractual_engagements SET scale_code = CASE scale_code WHEN 'E8' THEN 'BLC-D' ELSE 'BLC-C' END WHERE scale_code IN ('E8', 'E9');
UPDATE outsourced_deployments SET scale_code = CASE scale_code WHEN 'E8' THEN 'BLC-D' ELSE 'BLC-C' END WHERE scale_code IN ('E8', 'E9');
-- Oracle import staging is optional and absent in clean installations.
DO $$
BEGIN
    IF to_regclass('public.stg_oracle_designation_master') IS NOT NULL THEN
        UPDATE public.stg_oracle_designation_master SET scale = CASE scale WHEN 'E8' THEN 'BLC-D' ELSE 'BLC-C' END
        WHERE scale IN ('E8', 'E9');
        UPDATE public.stg_oracle_designation_master SET grade = CASE grade WHEN 'E8' THEN 'BLC-D' ELSE 'BLC-C' END
        WHERE grade IN ('E8', 'E9');
    END IF;
END $$;
SET CONSTRAINTS ALL IMMEDIATE;
DO $$ DECLARE fk record; BEGIN
    FOR fk IN SELECT * FROM board_grade_deferred_fks LOOP
        EXECUTE format('ALTER TABLE %s ALTER CONSTRAINT %I NOT DEFERRABLE', fk.conrelid::regclass, fk.conname);
    END LOOP;
END $$;
