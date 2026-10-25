-- JCIECCS demand is prepared before a PayrollBatch exists.  Preserve the legacy payroll_run_id
-- business key for historical snapshots, while allowing one submitted demand per salary month.
ALTER TABLE jcieccs_collection_batch
    ADD COLUMN IF NOT EXISTS salary_year INTEGER,
    ADD COLUMN IF NOT EXISTS salary_month INTEGER;

ALTER TABLE jcieccs_collection_batch
    ADD CONSTRAINT chk_jcieccs_demand_salary_month
    CHECK ((salary_year IS NULL AND salary_month IS NULL)
        OR (salary_year IS NOT NULL AND salary_month BETWEEN 1 AND 12));

CREATE UNIQUE INDEX IF NOT EXISTS uq_jcieccs_collection_batch_salary_month
    ON jcieccs_collection_batch (salary_year, salary_month)
    WHERE salary_year IS NOT NULL AND salary_month IS NOT NULL;
