-- V258: MED-6 - Medical Bill Workspace: Finance Examination, Sanction & TDS
--
-- Mirrors TA5's travel_claim finance-examination pattern (V219), applied to medical_claims, with
-- one structural difference: gross/TDS/advance/net are NOT flat columns on medical_claims but a
-- versioned medical_claim_finance_sanctions row (new sanction row every time Finance (re)sanctions,
-- whether due to a new submission version or a same-version correction) - MED-7 ties its DF/MD
-- gate to the exact sanction id, not the claim or submission version, because
-- MEDICAL_WORKFLOW_REQUIREMENTS.md explicitly requires renewed concurrence/approval after "a
-- material revision to the sanctioned bill, including amounts, TDS/advance adjustments" even
-- without a new employee submission. Finance may only reach a claim Bill Section has forwarded
-- (status VERIFIED_BY_HR, set by V257/MED-5).
--
-- Role codes are the EXISTING FIN_MAKER_DISB/FIN_ADMIN_DISB/FIN_ADMIN from V94 - no new role codes:
--   - FIN_MAKER_DISB (+ FIN_ADMIN_DISB/FIN_ADMIN): views the workspace/detail/history, adds
--     examination notes. Cannot return to Bill Section, sanction, or reject.
--   - FIN_ADMIN_DISB/FIN_ADMIN only: returns to Bill Section (mandatory reason), sanctions
--     (gross/TDS/advance/net, hands off to the EXISTING payment route unchanged - see MED-7/9), or
--     rejects.
--   - HR_ADMIN_BILL/HR_ADMIN are ALSO granted MEDICAL_CLAIM_FINANCE_VIEW (read-only), mirroring
--     TA5's HR_ADMIN_BILL/TRAVEL_CLAIM_FINANCE_VIEW grant - without it HR has no way to see a
--     Finance-returned claim before re-forwarding it (MED-5's existing forward action, reused).
--
-- NOT applied to operational jcihrms.
-- Flyway head after this migration: V258.
-- ============================================================================

-- ---- Permissions -----------------------------------------------------------

INSERT INTO permissions (code, description) VALUES
    ('MEDICAL_CLAIM_FINANCE_VIEW',
     'View the Medical Finance workspace and any HR-forwarded claim''s examination/sanction status/history.'),
    ('MEDICAL_CLAIM_FINANCE_EXAMINE',
     'Add an internal Finance examination note to an HR-forwarded medical claim, without changing its workflow status.'),
    ('MEDICAL_CLAIM_FINANCE_DECIDE',
     'Return an examined medical claim to Bill Section, sanction it (gross/TDS/advance/net), or reject it.')
ON CONFLICT (code) DO NOTHING;

INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('FIN_MAKER_DISB', 'MEDICAL_CLAIM_FINANCE_VIEW'),
    ('FIN_MAKER_DISB', 'MEDICAL_CLAIM_FINANCE_EXAMINE'),

    ('FIN_ADMIN_DISB', 'MEDICAL_CLAIM_FINANCE_VIEW'),
    ('FIN_ADMIN_DISB', 'MEDICAL_CLAIM_FINANCE_EXAMINE'),
    ('FIN_ADMIN_DISB', 'MEDICAL_CLAIM_FINANCE_DECIDE'),

    ('FIN_ADMIN', 'MEDICAL_CLAIM_FINANCE_VIEW'),
    ('FIN_ADMIN', 'MEDICAL_CLAIM_FINANCE_EXAMINE'),
    ('FIN_ADMIN', 'MEDICAL_CLAIM_FINANCE_DECIDE'),

    ('HR_ADMIN_BILL', 'MEDICAL_CLAIM_FINANCE_VIEW'),
    ('HR_ADMIN', 'MEDICAL_CLAIM_FINANCE_VIEW')
ON CONFLICT DO NOTHING;

-- ---- Finance examination fields on medical_claims ---------------------------

ALTER TABLE medical_claims
    ADD COLUMN finance_bill_status VARCHAR(30) NOT NULL DEFAULT 'PENDING_EXAMINATION',
    ADD COLUMN finance_bill_status_at TIMESTAMPTZ,
    ADD COLUMN finance_bill_status_by_employee_id BIGINT REFERENCES employees(id),
    ADD COLUMN finance_examination_note TEXT,
    ADD COLUMN finance_return_reason TEXT;

ALTER TABLE medical_claims
    ADD CONSTRAINT ck_medical_claim_finance_bill_status
        CHECK (finance_bill_status IN ('PENDING_EXAMINATION', 'UNDER_EXAMINATION', 'RETURNED_TO_BILL_SECTION', 'SANCTIONED'));

CREATE INDEX idx_medical_claim_finance_bill_status ON medical_claims (finance_bill_status);

-- ---- Versioned Finance sanction record --------------------------------------

CREATE TABLE medical_claim_finance_sanctions (
    id                          BIGSERIAL       PRIMARY KEY,

    claim_id                    BIGINT          NOT NULL
        REFERENCES medical_claims(id) ON DELETE RESTRICT,
    submission_id                BIGINT          NOT NULL
        REFERENCES medical_claim_submissions(id) ON DELETE RESTRICT,

    sanctioned_by_employee_id    BIGINT          NOT NULL REFERENCES employees(id),
    sanctioned_at                 TIMESTAMPTZ     NOT NULL DEFAULT now(),

    gross_sanctioned_amount       NUMERIC(12,2)   NOT NULL,
    tds_amount                    NUMERIC(12,2)   NOT NULL DEFAULT 0,
    advance_adjustment_amount     NUMERIC(12,2)   NOT NULL DEFAULT 0,
    net_payable_amount            NUMERIC(12,2)   NOT NULL,

    remarks                        TEXT,

    CONSTRAINT ck_medical_claim_finance_sanction_amounts CHECK (
        gross_sanctioned_amount >= 0 AND tds_amount >= 0 AND advance_adjustment_amount >= 0 AND net_payable_amount >= 0
        AND net_payable_amount = gross_sanctioned_amount - tds_amount - advance_adjustment_amount
    )
);

CREATE INDEX ix_medical_claim_finance_sanctions_claim ON medical_claim_finance_sanctions(claim_id);

COMMENT ON TABLE medical_claim_finance_sanctions IS
    'MED-6: one row per Finance sanction decision - a resubmission or a same-version correction '
    'both create a NEW row rather than updating the previous one, so MED-7''s DF/MD gate can tie '
    'its decisions to the exact sanction (not just the claim or submission version) and correctly '
    'invalidate on ANY material revision, per MEDICAL_WORKFLOW_REQUIREMENTS.md.';
