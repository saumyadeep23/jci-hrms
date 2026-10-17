-- PIMS Phase 2B-2: All-Section Governance Completion + Bank Account Security
-- Correction. V127/V128 are untouched (not rewritten). Purely additive.
--
-- BANK ACCOUNT (the critical item): employee_bank_accounts already had
-- PENDING_VERIFICATION/REJECTED in its status CHECK constraint and
-- verified_by/verified_at columns since V30 - that verification lifecycle
-- was simply never wired to any code path (EmployeeBankAccountService.
-- addAccount() always inserted status=ACTIVE/is_primary_disbursal=true
-- directly, reachable by the employee themselves via the existing isSelf
-- @PreAuthorize gate - a real, confirmed, pre-existing control defect: an
-- employee could change their own salary-disbursement account with zero HR
-- review). This migration completes that already-designed-but-dormant
-- lifecycle rather than building a parallel one - see
-- EmployeeBankAccountService for the application-side fix. Reusing
-- fn_sync_employee_bank_change (V30, unmodified) means the archive/
-- denormalize-into-employees logic only ever fires on the actual approval
-- UPDATE (status/is_primary_disbursal -> ACTIVE/true), never on the
-- employee's initial PENDING_VERIFICATION submission.

ALTER TABLE employee_bank_accounts
    ADD COLUMN version              BIGINT       NOT NULL DEFAULT 0,
    ADD COLUMN reason                TEXT,
    ADD COLUMN requested_by          BIGINT       REFERENCES employees (id),
    ADD COLUMN scrutinized_by        BIGINT       REFERENCES employees (id),
    ADD COLUMN scrutinized_at        TIMESTAMPTZ,
    ADD COLUMN scrutiny_remarks      TEXT,
    ADD COLUMN rejection_remarks     TEXT;

-- At most one PENDING_VERIFICATION bank-change request per employee at a
-- time - same partial-unique-index convention as V127's
-- ux_ppcr_pending_per_employee_type.
CREATE UNIQUE INDEX ux_bank_account_pending_per_employee
    ON employee_bank_accounts (employee_id)
    WHERE status = 'PENDING_VERIFICATION' AND deleted_at IS NULL;

-- QUALIFICATION (ADD or CORRECT) change requests - single-entity requests,
-- reuses EmployeeQualificationService's own create()/update() on approval so
-- validation never diverges from the direct-HR path. A submitted request
-- never auto-verifies the resulting qualification (Spec Section 7) - the
-- pre-existing verify() action/endpoint remains the only way to flip
-- is_verified, applied separately by HR after approval. Single-step HR
-- review (PENDING -> APPROVED/REJECTED, PERSONNEL_CHANGE_APPROVE) - no
-- separate scrutiny sub-step, unlike the Bank Account item.
CREATE TABLE qualification_change_requests (
    id                          BIGSERIAL     PRIMARY KEY,
    request_number              VARCHAR(30)   NOT NULL UNIQUE,
    employee_id                 BIGINT        NOT NULL REFERENCES employees (id),
    request_type                VARCHAR(10)   NOT NULL,
    existing_qualification_id   BIGINT        REFERENCES employee_qualifications (id),

    current_snapshot            TEXT,
    requested_payload           TEXT          NOT NULL,

    reason                      TEXT          NOT NULL,
    evidence_s3_key              VARCHAR(500),
    evidence_original_filename   VARCHAR(255),

    status                      VARCHAR(20)   NOT NULL DEFAULT 'PENDING',

    raised_by                   BIGINT        NOT NULL REFERENCES employees (id),
    raised_at                   TIMESTAMPTZ   NOT NULL DEFAULT now(),

    reviewed_by                 BIGINT        REFERENCES employees (id),
    reviewed_at                 TIMESTAMPTZ,
    review_remarks               TEXT,

    resulting_qualification_id  BIGINT        REFERENCES employee_qualifications (id),

    created_at                  TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at                  TIMESTAMPTZ   NOT NULL DEFAULT now(),
    version                     BIGINT        NOT NULL DEFAULT 0,

    CONSTRAINT ck_qcr_request_type CHECK (request_type IN ('ADD', 'CORRECT')),
    CONSTRAINT ck_qcr_correct_has_existing CHECK (request_type = 'ADD' OR existing_qualification_id IS NOT NULL),
    CONSTRAINT ck_qcr_status CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED', 'WITHDRAWN'))
);

CREATE INDEX idx_qcr_employee ON qualification_change_requests (employee_id);
CREATE INDEX idx_qcr_status ON qualification_change_requests (status);

-- FAMILY & NOMINEE composite change requests - carries the SAME whole-
-- register payload shape the existing HR "Save Changes" action already uses
-- (EmployeeFamilyNomineeCompositeRequest/Response, serialized as JSON) so
-- approval can call EmployeeFamilyNomineeCompositeService.save() unchanged -
-- every existing validation (PF/Gratuity 100% share-sum, single-instance
-- FATHER/MOTHER/SPOUSE relationships) applies identically on the governed
-- ESS path, not a second reimplementation of those rules.
CREATE TABLE family_nominee_change_requests (
    id                  BIGSERIAL     PRIMARY KEY,
    request_number      VARCHAR(30)   NOT NULL UNIQUE,
    employee_id         BIGINT        NOT NULL REFERENCES employees (id),

    current_snapshot    TEXT          NOT NULL,
    requested_payload   TEXT          NOT NULL,

    reason               TEXT          NOT NULL,
    status               VARCHAR(20)   NOT NULL DEFAULT 'PENDING',

    raised_by            BIGINT        NOT NULL REFERENCES employees (id),
    raised_at            TIMESTAMPTZ   NOT NULL DEFAULT now(),

    reviewed_by          BIGINT        REFERENCES employees (id),
    reviewed_at          TIMESTAMPTZ,
    review_remarks        TEXT,

    created_at            TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at            TIMESTAMPTZ   NOT NULL DEFAULT now(),
    version               BIGINT        NOT NULL DEFAULT 0,

    CONSTRAINT ck_fncr_status CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED', 'WITHDRAWN'))
);

CREATE INDEX idx_fncr_employee ON family_nominee_change_requests (employee_id);
CREATE INDEX idx_fncr_status ON family_nominee_change_requests (status);

CREATE UNIQUE INDEX ux_fncr_pending_per_employee
    ON family_nominee_change_requests (employee_id)
    WHERE status = 'PENDING';

-- RBAC: activates the previously-idle HR_MAKER_PERS (scrutiny)/HR_ADMIN_PERS
-- (approve/reject) role pair (V94) for the first time - the "Personnel
-- administration - maker/checker" roles those two rows were seeded for but
-- never granted any permission. Deliberately NOT granted to legacy HR_ADMIN
-- - approval of Bank/Qualification/Family/Nominee changes is meant to be a
-- narrower, explicitly-assigned authority than general HR administration
-- (Spec: "Do not reduce consequential fields to any HR user approves").
INSERT INTO permissions (code, description) VALUES
    ('PERSONNEL_CHANGE_VIEW',    'View Bank Account/Qualification/Family/Nominee change requests'),
    ('PERSONNEL_CHANGE_PREPARE', 'Scrutinize a Bank Account/Qualification/Family/Nominee change request (maker)'),
    ('PERSONNEL_CHANGE_APPROVE', 'Approve or reject a Bank Account/Qualification/Family/Nominee change request (checker)');

INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('HR_MAKER_PERS', 'PERSONNEL_CHANGE_VIEW'), ('HR_MAKER_PERS', 'PERSONNEL_CHANGE_PREPARE');
INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('HR_ADMIN_PERS', 'PERSONNEL_CHANGE_VIEW'), ('HR_ADMIN_PERS', 'PERSONNEL_CHANGE_APPROVE');
