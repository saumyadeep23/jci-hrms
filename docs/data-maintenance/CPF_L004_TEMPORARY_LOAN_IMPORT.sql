-- CPF L004 (temporary/refundable loan) import
--
-- Purpose: stage the supplied sanction and principal-instalment extracts, validate them,
-- then import them into cpf_loan_applications.
--
-- Important: this script intentionally does NOT infer the cutover outstanding principal
-- or recovered instalment count.  The supplied recovery extract below populates them.
-- It does not create corresponding CPF-ledger/passbook rows because the source has a
-- month/year but no ledger value date. Load those only through a separately reconciled
-- ledger migration.

BEGIN;

CREATE TABLE IF NOT EXISTS cpf_l004_loan_import_staging (
    loan_issue_id                    VARCHAR(50) PRIMARY KEY,
    -- Source EMP_ID is the HRMS employee_code, not employees.id.
    employee_code                    VARCHAR(50) NOT NULL,
    loan_code                        VARCHAR(20) NOT NULL,
    date_of_issue                    DATE NOT NULL,
    loan_amount                      NUMERIC(12,2) NOT NULL CHECK (loan_amount > 0),
    source_status                    INTEGER NOT NULL,
    install_type_code                VARCHAR(10) NOT NULL,
    total_principal_installments     INTEGER NOT NULL CHECK (total_principal_installments > 0),
    monthly_principal_instalment     NUMERIC(12,2) NOT NULL CHECK (monthly_principal_instalment > 0),

    -- Mandatory cutover values. Populate from actual recovery history; do not estimate from dates.
    recovered_principal_installments INTEGER,
    outstanding_principal            NUMERIC(12,2),
    include_in_hrms                  BOOLEAN NOT NULL DEFAULT TRUE,
    exclusion_reason                 TEXT,
    import_remarks                   TEXT,
    loaded_at                        TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT ck_cpf_l004_import_outstanding
        CHECK (outstanding_principal IS NULL OR (outstanding_principal >= 0 AND outstanding_principal <= loan_amount))
);

-- Exact source recovery detail. payment_period represents the supplied month/year only;
-- it is not asserted to be the actual day on which the payroll recovery was posted.
CREATE TABLE IF NOT EXISTS cpf_l004_loan_recovery_import_staging (
    loan_issue_id           VARCHAR(50) NOT NULL REFERENCES cpf_l004_loan_import_staging (loan_issue_id),
    payment_period          DATE NOT NULL,
    install_type_code       VARCHAR(10) NOT NULL,
    amount_paying           NUMERIC(12,2) NOT NULL CHECK (amount_paying > 0),
    installments_paying     INTEGER NOT NULL CHECK (installments_paying > 0),
    is_cash_deposit         BOOLEAN NOT NULL DEFAULT FALSE,
    loaded_at               TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (loan_issue_id, payment_period, install_type_code)
);

INSERT INTO cpf_l004_loan_import_staging (
    loan_issue_id, employee_code, loan_code, date_of_issue, loan_amount, source_status,
    install_type_code, total_principal_installments, monthly_principal_instalment
) VALUES
    ('CP-5037', '2825', 'L004', DATE '2023-03-01', 431250.00, 1, 'p', 46,  9375.00),
    ('CP-5040', '2802', 'L004', DATE '2023-10-01', 300000.00, 1, 'p', 48,  6250.00),
    ('CP-5041', '2817', 'L004', DATE '2023-10-01', 450000.00, 1, 'p', 45, 10000.00),
    ('CP-5043', '2803', 'L004', DATE '2024-09-01', 330000.00, 1, 'p', 48,  6875.00),
    ('CP-5044', '2809', 'L004', DATE '2024-09-01', 249600.00, 1, 'p', 48,  5200.00),
    ('CP-5046', '2828', 'L004', DATE '2025-01-01', 565000.00, 1, 'p', 48, 11771.00),
    ('CP-5047', '2854', 'L004', DATE '2025-01-01', 240000.00, 1, 'p', 48,  5000.00),
    ('CP-5048', '2819', 'L004', DATE '2025-04-01', 280000.00, 1, 'p', 48,  5833.00),
    ('CP-5049', '2822', 'L004', DATE '2025-06-01', 441600.00, 1, 'p', 48,  9200.00),
    ('CP-5050', '2800', 'L004', DATE '2025-11-01', 500000.00, 1, 'p', 40, 12500.00),
    ('CP-5051', '2827', 'L004', DATE '2025-11-01', 320000.00, 1, 'p', 40,  8000.00)
ON CONFLICT (loan_issue_id) DO UPDATE SET
    employee_code = EXCLUDED.employee_code,
    loan_code = EXCLUDED.loan_code,
    date_of_issue = EXCLUDED.date_of_issue,
    loan_amount = EXCLUDED.loan_amount,
    source_status = EXCLUDED.source_status,
    install_type_code = EXCLUDED.install_type_code,
    total_principal_installments = EXCLUDED.total_principal_installments,
    monthly_principal_instalment = EXCLUDED.monthly_principal_instalment,
    loaded_at = CURRENT_TIMESTAMP;

-- CP-5040 belongs to a separated employee. Keep the source and recovery details in staging for
-- audit, but exclude this loan from all active-HRMS CPF loan and batch-recovery inserts.
UPDATE cpf_l004_loan_import_staging
SET include_in_hrms = FALSE,
    exclusion_reason = 'Employee separated; historical loan is outside the active HRMS CPF import scope'
WHERE loan_issue_id = 'CP-5040';

-- The supplied recovery extract contains 250 principal-only monthly recoveries.
-- Its periods are continuous for each loan. CP-5048's first recovery is 5,849.00;
-- all later CP-5048 recoveries are 5,833.00. All source IS_CASH_DEPOSIT values are 0.
WITH source_schedule (loan_issue_id, first_period, last_period, first_amount) AS (
    VALUES
        ('CP-5037', DATE '2023-05-01', DATE '2026-09-01',  9375.00::NUMERIC),
        ('CP-5040', DATE '2023-10-01', DATE '2026-09-01',  6250.00::NUMERIC),
        ('CP-5041', DATE '2023-11-01', DATE '2026-09-01', 10000.00::NUMERIC),
        ('CP-5043', DATE '2024-10-01', DATE '2026-09-01',  6875.00::NUMERIC),
        ('CP-5044', DATE '2024-12-01', DATE '2026-09-01',  5200.00::NUMERIC),
        ('CP-5046', DATE '2025-02-01', DATE '2026-09-01', 11771.00::NUMERIC),
        ('CP-5047', DATE '2025-02-01', DATE '2026-09-01',  5000.00::NUMERIC),
        ('CP-5048', DATE '2025-05-01', DATE '2026-09-01',  5849.00::NUMERIC),
        ('CP-5049', DATE '2025-07-01', DATE '2026-09-01',  9200.00::NUMERIC),
        ('CP-5050', DATE '2025-12-01', DATE '2026-09-01', 12500.00::NUMERIC),
        ('CP-5051', DATE '2025-12-01', DATE '2026-09-01',  8000.00::NUMERIC)
)
INSERT INTO cpf_l004_loan_recovery_import_staging (
    loan_issue_id, payment_period, install_type_code, amount_paying, installments_paying, is_cash_deposit
)
SELECT s.loan_issue_id,
       period::DATE,
       'p',
       CASE
           WHEN s.loan_issue_id = 'CP-5048' AND period::DATE > s.first_period THEN 5833.00::NUMERIC
           ELSE s.first_amount
       END,
       1,
       FALSE
FROM source_schedule s
CROSS JOIN LATERAL generate_series(s.first_period, s.last_period, INTERVAL '1 month') AS period
ON CONFLICT (loan_issue_id, payment_period, install_type_code) DO UPDATE SET
    amount_paying = EXCLUDED.amount_paying,
    installments_paying = EXCLUDED.installments_paying,
    is_cash_deposit = EXCLUDED.is_cash_deposit,
    loaded_at = CURRENT_TIMESTAMP;

-- Derive each loan's cutover position from the imported transaction history.
UPDATE cpf_l004_loan_import_staging l
SET recovered_principal_installments = r.installments_paid,
    outstanding_principal = l.loan_amount - r.principal_paid,
    import_remarks = 'Derived from supplied principal-only recovery detail through 2026-09'
FROM (
    SELECT loan_issue_id,
           SUM(installments_paying)::INTEGER AS installments_paid,
           SUM(amount_paying) AS principal_paid
    FROM cpf_l004_loan_recovery_import_staging
    WHERE lower(install_type_code) = 'p'
    GROUP BY loan_issue_id
) r
WHERE l.loan_issue_id = r.loan_issue_id;

-- Validation report: it must return zero rows before the INSERT below is enabled/run.
SELECT s.loan_issue_id,
       CASE
           WHEN s.loan_code <> 'L004' THEN 'Unexpected loan code'
           WHEN lower(s.install_type_code) <> 'p' THEN 'Not a principal instalment row'
           WHEN s.source_status <> 1 THEN 'Unmapped source status'
           WHEN e.id IS NULL THEN 'Employee code does not exist in employees'
           WHEN s.recovered_principal_installments IS NULL THEN 'Recovered principal instalments not supplied'
           WHEN s.recovered_principal_installments < 0
                OR s.recovered_principal_installments > s.total_principal_installments THEN 'Invalid recovered instalment count'
           WHEN s.outstanding_principal IS NULL THEN 'Outstanding principal not supplied'
           WHEN EXISTS (SELECT 1 FROM cpf_loan_applications l WHERE l.loan_application_no = s.loan_issue_id)
                THEN 'Already present in cpf_loan_applications'
           WHEN r.id IS NULL THEN 'No statutory CPF loan rate covers the issue date'
       END AS validation_error
FROM cpf_l004_loan_import_staging s
LEFT JOIN employees e ON e.employee_code = s.employee_code
LEFT JOIN LATERAL (
    SELECT id
    FROM cpf_statutory_interest_rates
    WHERE is_active = TRUE
      AND s.date_of_issue BETWEEN effective_from AND effective_to
    ORDER BY effective_from DESC
    LIMIT 1
) r ON TRUE
WHERE s.include_in_hrms = TRUE
  AND (s.loan_code <> 'L004'
   OR lower(s.install_type_code) <> 'p'
   OR s.source_status <> 1
   OR e.id IS NULL
   OR s.recovered_principal_installments IS NULL
   OR s.recovered_principal_installments < 0
   OR s.recovered_principal_installments > s.total_principal_installments
   OR s.outstanding_principal IS NULL
   OR EXISTS (SELECT 1 FROM cpf_loan_applications l WHERE l.loan_application_no = s.loan_issue_id)
   OR r.id IS NULL);

-- Final import.
-- Run only after the validation query returns no rows.
-- `interest_rate`, `total_interest_amount`, and `outstanding_interest` are loaded now so that
-- the recovery engine can move from PRINCIPAL to INTEREST after the principal is cleared.
INSERT INTO cpf_loan_applications (
    loan_application_no, employee_id, loan_type, purpose,
    applied_amount, sanctioned_amount, sanction_order_no, sanction_date,
    monthly_recovery_principal, monthly_recovery_interest,
    total_installments, recovered_installments, outstanding_balance,
    status, disbursed_at,
    base_cpf_rate, interest_rate,
    total_interest_amount, outstanding_interest,
    total_interest_installments, recovered_interest_installments,
    recovery_phase, is_preclosed,
    sanc_nrw_ee, sanc_nrw_er, sanc_nrw_vpf,
    application_reason
)
SELECT
    s.loan_issue_id,
    e.id,
    'REFUNDABLE_LOAN',
    'TEMPORARY_LOAN',
    s.loan_amount,
    s.loan_amount,
    s.loan_issue_id,
    s.date_of_issue,
    s.monthly_principal_instalment,
    ROUND(((s.total_principal_installments + 1)::NUMERIC * s.loan_amount * r.effective_loan_rate / 2400)
          / CEIL(s.total_principal_installments::NUMERIC / p.principal_installments_per_interest_installment), 2),
    s.total_principal_installments,
    s.recovered_principal_installments,
    s.outstanding_principal,
    'DISBURSED',
    s.date_of_issue::TIMESTAMPTZ,
    r.base_cpf_rate,
    r.effective_loan_rate,
    ROUND((s.total_principal_installments + 1)::NUMERIC * s.loan_amount * r.effective_loan_rate / 2400, 2),
    ROUND((s.total_principal_installments + 1)::NUMERIC * s.loan_amount * r.effective_loan_rate / 2400, 2),
    CEIL(s.total_principal_installments::NUMERIC / p.principal_installments_per_interest_installment)::INTEGER,
    0,
    'PRINCIPAL',
    FALSE,
    0, 0, 0,
    'Imported legacy L004 temporary CPF loan'
FROM cpf_l004_loan_import_staging s
JOIN employees e ON e.employee_code = s.employee_code
JOIN LATERAL (
    SELECT base_cpf_rate, effective_loan_rate
    FROM cpf_statutory_interest_rates
    WHERE is_active = TRUE
      AND s.date_of_issue BETWEEN effective_from AND effective_to
    ORDER BY effective_from DESC
    LIMIT 1
) r ON TRUE
JOIN cpf_loan_recovery_policy p ON p.effective_to IS NULL
WHERE s.loan_code = 'L004'
  AND s.include_in_hrms = TRUE
  AND lower(s.install_type_code) = 'p'
  AND s.source_status = 1
  AND s.recovered_principal_installments IS NOT NULL
  AND s.outstanding_principal IS NOT NULL
  AND NOT EXISTS (
      SELECT 1 FROM cpf_loan_applications l WHERE l.loan_application_no = s.loan_issue_id
  );

-- Capture historical recovery detail outside cpf_loan_batch_recovery. That table is reserved for
-- recoveries posted by actual HRMS payroll batches and therefore requires payroll_batch_id.
-- The passbook history was migrated separately and may predate the loan-row import, leaving
-- cpf_trust_member_ledger_entries.loan_id NULL. Match it by member, payroll month/year, entry
-- type and exact principal amount; only an unambiguous match may be linked.
INSERT INTO cpf_legacy_loan_recoveries (
    loan_id, recovery_period, recovery_phase, amount_recovered, installments_recovered,
    is_cash_deposit, source_reference, ledger_entry_id, remarks
)
SELECT l.id,
       r.payment_period,
       'PRINCIPAL',
       r.amount_paying,
       r.installments_paying,
       r.is_cash_deposit,
       r.loan_issue_id,
       ledger.id,
       'Imported L004 temporary CPF loan principal recovery'
FROM cpf_l004_loan_recovery_import_staging r
JOIN cpf_l004_loan_import_staging s
  ON s.loan_issue_id = r.loan_issue_id
JOIN cpf_loan_applications l
  ON l.loan_application_no = r.loan_issue_id
LEFT JOIN LATERAL (
    SELECT MIN(e.id) AS id
    FROM cpf_trust_member_ledger_entries e
    WHERE e.employee_id = l.employee_id
      -- Legacy passbook migration retained the recovery inside its PAYROLL_MONTHLY row;
      -- new HRMS-posted recoveries use LOAN_REPAYMENT.
      AND e.entry_type IN ('PAYROLL_MONTHLY', 'LOAN_REPAYMENT')
      AND e.sal_month = EXTRACT(MONTH FROM r.payment_period)::INTEGER
      AND e.sal_year = EXTRACT(YEAR FROM r.payment_period)::INTEGER
      AND e.loan_repay_principal = r.amount_paying
      AND (e.loan_id IS NULL OR e.loan_id = l.id)
    HAVING COUNT(*) = 1
) ledger ON TRUE
WHERE s.include_in_hrms = TRUE
ORDER BY l.id, r.payment_period
ON CONFLICT (loan_id, recovery_period, recovery_phase) DO UPDATE
SET ledger_entry_id = COALESCE(cpf_legacy_loan_recoveries.ledger_entry_id, EXCLUDED.ledger_entry_id);

-- Backfill the loan reference on the separately migrated passbook entry. This changes no financial
-- amount or running balance; it only restores the relationship to the imported CPF loan.
UPDATE cpf_trust_member_ledger_entries e
SET loan_id = r.loan_id
FROM cpf_legacy_loan_recoveries r
WHERE e.id = r.ledger_entry_id
  AND e.loan_id IS NULL;

-- Review inserted records before committing.
SELECT loan_application_no, employee_id, sanctioned_amount, total_installments,
       recovered_installments, outstanding_balance, outstanding_interest, recovery_phase, status
FROM cpf_loan_applications
WHERE loan_application_no IN (SELECT loan_issue_id FROM cpf_l004_loan_import_staging WHERE include_in_hrms = TRUE)
ORDER BY loan_application_no;

SELECT l.loan_application_no, COUNT(*) AS recovery_rows,
       SUM(r.amount_recovered) AS principal_recovered,
       COUNT(r.ledger_entry_id) AS linked_ledger_rows
FROM cpf_legacy_loan_recoveries r
JOIN cpf_loan_applications l ON l.id = r.loan_id
WHERE l.loan_application_no IN (SELECT loan_issue_id FROM cpf_l004_loan_import_staging WHERE include_in_hrms = TRUE)
GROUP BY l.loan_application_no
ORDER BY l.loan_application_no;

-- Use COMMIT only after reconciling the review query. Otherwise use ROLLBACK.
-- COMMIT;
ROLLBACK;
