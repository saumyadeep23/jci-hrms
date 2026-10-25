-- V264: CEA 7-tab workspace - INSERT-only action/audit trail, mirrors medical_claim_actions (V257)/
-- travel_claim_actions (V209). EmployeeCeaClaim already implements Auditable and is already recorded
-- into the generic audit_logs table (field-diff only, no remarks/role) - this table is the SAME
-- "keep both" pattern Medical and TA/DA use: Auditable stays for generic compliance diffing, this
-- purpose-built table backs the user-facing "Claim Log & Trail"/"Claim Register" audit logbook,
-- written explicitly in CeaClaimService inside the same @Transactional method as the state change.
--
-- actor_employee_code and actor_full_name are denormalized at write time (not a live join) so the
-- trail survives an employee's code/name changing later - same reasoning as
-- MedicalClaimAction.actorEmployeeCode. "Role" is not stored as a separate column: it is derived
-- from action_type at read time (SUBMIT/DOCUMENT_UPLOAD -> Employee, HR_* -> HR Officer,
-- FINANCE_* -> Finance Officer, PAYROLL_PICKUP -> System) since a stored RBAC role would describe
-- the actor's CURRENT roles, not necessarily the capacity they acted in.
--
-- Also adds the spousal/anti-double-claim declaration attestation (from the approved design
-- prototype's "same benefit has not been claimed by my spouse" checkbox) and a supporting index for
-- the new period-overlap-prevention query in CeaClaimService.
--
-- NOT applied to operational jcihrms.
-- Flyway head after this migration: V264.
-- ============================================================================

ALTER TABLE employee_cea_claims
    ADD COLUMN spousal_declaration_accepted BOOLEAN NOT NULL DEFAULT false;

CREATE INDEX ix_cea_claims_dependent_type_year ON employee_cea_claims(dependent_id, claim_type, academic_year);

CREATE TABLE employee_cea_claim_actions (
    id                      BIGSERIAL       PRIMARY KEY,

    claim_id                BIGINT          NOT NULL REFERENCES employee_cea_claims(id) ON DELETE RESTRICT,

    action_type             VARCHAR(30)     NOT NULL,

    actor_employee_id       BIGINT          NOT NULL REFERENCES employees(id),
    actor_employee_code     VARCHAR(20)     NOT NULL,
    actor_full_name         VARCHAR(200)    NOT NULL,

    from_status             VARCHAR(30),
    to_status                VARCHAR(30),

    claimed_amount           NUMERIC(12,2),
    admissible_amount         NUMERIC(12,2),
    passed_amount              NUMERIC(12,2),

    remarks                      TEXT,
    acted_at                       TIMESTAMPTZ     NOT NULL DEFAULT now(),

    CONSTRAINT ck_cea_claim_action_type CHECK (action_type IN (
        'SUBMIT', 'DOCUMENT_UPLOAD', 'HR_VERIFY', 'HR_REJECT',
        'FINANCE_SANCTION', 'FINANCE_REJECT', 'PAYROLL_PICKUP'
    ))
);

CREATE INDEX ix_cea_claim_actions_claim ON employee_cea_claim_actions(claim_id, acted_at);

COMMENT ON TABLE employee_cea_claim_actions IS
    'CEA claim lifecycle trail - the authoritative source for the Claim Log & Trail tab and the '
    'Claim Register''s per-claim audit logbook. Never updated or deleted.';
