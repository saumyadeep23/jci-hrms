-- Payments & Remittance Workspace - core schema.
--
-- Design (see the approved plan): the liability's ALLOCATION and ITEM are stable rows that are never
-- replaced. Everything that can legitimately change (the payment instruction) or be retried (a bank
-- submission) is its own immutable, append-only child row. source_type/source_id is a polymorphic
-- reference to one of four existing, UNTOUCHED tables - payroll_monthly_records (sourceId = tran_id),
-- claim_supplementary_bills, supplementary_disbursements, terminal_settlement_beneficiaries - exactly
-- the same string+id convention claim_supplementary_bills itself already uses for ITS OWN source_type.

CREATE TABLE remittance_batches (
    id                      BIGSERIAL PRIMARY KEY,
    batch_no                VARCHAR(50) NOT NULL UNIQUE,
    office_id               BIGINT REFERENCES ro_master(id),
    payment_method          VARCHAR(20) NOT NULL CHECK (payment_method IN ('NEFT', 'RTGS', 'CHEQUE', 'MANUAL')),
    status                  VARCHAR(30) NOT NULL DEFAULT 'DRAFT'
                                CHECK (status IN ('DRAFT', 'SUBMITTED_FOR_AUTHORIZATION', 'AUTHORIZED', 'RETURNED',
                                                   'BANK_SUBMITTED', 'PARTIALLY_COMPLETED', 'COMPLETED', 'CANCELLED')),
    maker_employee_id       BIGINT NOT NULL REFERENCES employees(id),
    authorizer_employee_id  BIGINT REFERENCES employees(id),
    authorized_at           TIMESTAMPTZ,
    return_reason           TEXT,
    bank_advice_reference   VARCHAR(120),
    bank_submitted_by       BIGINT REFERENCES employees(id),
    bank_submitted_at       TIMESTAMPTZ,
    total_amount            NUMERIC(14, 2) NOT NULL DEFAULT 0,
    version                 BIGINT NOT NULL DEFAULT 0,
    created_at              TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at              TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- Single authoritative reservation per liability (plan §4/§8): survives retry (retries reuse the
-- same row), and once RELEASED can never become allocatable again through that row - a genuinely new
-- future attempt requires a brand-new row, which this partial unique index permits once the old one
-- is RELEASED.
CREATE TABLE remittance_allocations (
    id                BIGSERIAL PRIMARY KEY,
    source_type       VARCHAR(40) NOT NULL,
    source_id         BIGINT NOT NULL,
    status            VARCHAR(20) NOT NULL DEFAULT 'RESERVED' CHECK (status IN ('RESERVED', 'RELEASED')),
    item_id           BIGINT,
    created_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    released_at       TIMESTAMPTZ,
    released_by       BIGINT REFERENCES employees(id),
    released_reason   TEXT
);
CREATE UNIQUE INDEX uq_remittance_allocation_reserved
    ON remittance_allocations (source_type, source_id) WHERE status = 'RESERVED';

-- STABLE - one row per liability for its entire remittance life, never replaced on retry or revision.
CREATE TABLE remittance_items (
    id                      BIGSERIAL PRIMARY KEY,
    allocation_id           BIGINT NOT NULL UNIQUE REFERENCES remittance_allocations(id),
    batch_id                BIGINT NOT NULL REFERENCES remittance_batches(id),
    source_type             VARCHAR(40) NOT NULL,
    source_id               BIGINT NOT NULL,
    employee_id             BIGINT REFERENCES employees(id),
    status                  VARCHAR(30) NOT NULL DEFAULT 'ALLOCATED'
                                CHECK (status IN ('ALLOCATED', 'AUTHORIZED', 'SUBMITTED', 'PAID', 'FAILED',
                                                   'UNDER_INVESTIGATION', 'CANCELLED')),
    posting_status          VARCHAR(20) NOT NULL DEFAULT 'NOT_REQUIRED_YET'
                                CHECK (posting_status IN ('NOT_REQUIRED_YET', 'PENDING', 'POSTED', 'POSTING_FAILED')),
    posting_error           TEXT,
    posting_attempts        INT NOT NULL DEFAULT 0,
    current_revision_id     BIGINT,
    created_at              TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at              TIMESTAMPTZ NOT NULL DEFAULT now()
);
ALTER TABLE remittance_allocations
    ADD CONSTRAINT fk_remittance_allocation_item FOREIGN KEY (item_id) REFERENCES remittance_items(id);
CREATE INDEX idx_remittance_items_batch ON remittance_items (batch_id);

-- IMMUTABLE - one row per material-field version of the payment instruction. A retry references the
-- SAME revision (nothing changed); a material change creates a NEW revision and supersedes the old
-- one (superseded_at set, never edited/deleted). Beneficiary details are always stored in full here -
-- a masked value cannot generate a real payment instruction; masking is applied only in API responses.
CREATE TABLE remittance_item_instruction_revisions (
    id                                  BIGSERIAL PRIMARY KEY,
    item_id                             BIGINT NOT NULL REFERENCES remittance_items(id),
    revision_no                         INT NOT NULL,
    amount                              NUMERIC(14, 2) NOT NULL,
    payment_method                      VARCHAR(20) NOT NULL CHECK (payment_method IN ('NEFT', 'RTGS', 'CHEQUE', 'MANUAL')),
    beneficiary_bank_account_id         BIGINT REFERENCES employee_bank_accounts(id),
    beneficiary_bank_account_version    BIGINT,
    beneficiary_account_no              VARCHAR(40) NOT NULL,
    beneficiary_ifsc                    VARCHAR(20) NOT NULL,
    beneficiary_name                    VARCHAR(150) NOT NULL,
    source_status_at_capture            VARCHAR(40) NOT NULL,
    source_signature_at_capture         VARCHAR(200) NOT NULL,
    prepared_by                         BIGINT NOT NULL REFERENCES employees(id),
    authorized_by                       BIGINT REFERENCES employees(id),
    authorized_at                       TIMESTAMPTZ,
    superseded_at                       TIMESTAMPTZ,
    created_at                          TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (item_id, revision_no)
);
ALTER TABLE remittance_items
    ADD CONSTRAINT fk_remittance_item_current_revision FOREIGN KEY (current_revision_id) REFERENCES remittance_item_instruction_revisions(id);

-- IMMUTABLE - one row per bank-submission try. A resubmit of an UNCHANGED instruction after a
-- confirmed failure creates a new attempt referencing the SAME instruction_revision_id.
CREATE TABLE remittance_item_attempts (
    id                         BIGSERIAL PRIMARY KEY,
    item_id                    BIGINT NOT NULL REFERENCES remittance_items(id),
    instruction_revision_id    BIGINT NOT NULL REFERENCES remittance_item_instruction_revisions(id),
    attempt_no                 INT NOT NULL,
    submitted_at               TIMESTAMPTZ NOT NULL DEFAULT now(),
    submitted_by               BIGINT NOT NULL REFERENCES employees(id),
    bank_reference_requested   VARCHAR(120),
    finalized_outcome_id       BIGINT,
    created_at                 TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (item_id, attempt_no)
);
CREATE INDEX idx_remittance_item_attempts_item ON remittance_item_attempts (item_id);

-- APPEND-ONLY - one row per reconciliation event, never updated or deleted, even a duplicate/late/
-- conflicting one. evidence_reference is mandatory for SUCCESS/FAILURE (never finalize on a bare
-- operator claim) and optional only for UNKNOWN.
CREATE TABLE remittance_item_attempt_outcomes (
    id                          BIGSERIAL PRIMARY KEY,
    attempt_id                  BIGINT NOT NULL REFERENCES remittance_item_attempts(id),
    outcome                     VARCHAR(10) NOT NULL CHECK (outcome IN ('SUCCESS', 'FAILURE', 'UNKNOWN')),
    bank_reference_confirmed    VARCHAR(120),
    evidence_reference          VARCHAR(200),
    reason                      TEXT,
    recorded_by                 BIGINT NOT NULL REFERENCES employees(id),
    recorded_at                 TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_outcome_evidence CHECK (outcome = 'UNKNOWN' OR evidence_reference IS NOT NULL)
);
ALTER TABLE remittance_item_attempts
    ADD CONSTRAINT fk_remittance_attempt_finalized_outcome FOREIGN KEY (finalized_outcome_id) REFERENCES remittance_item_attempt_outcomes(id);
CREATE INDEX idx_remittance_outcomes_attempt ON remittance_item_attempt_outcomes (attempt_id);

-- One row per detected late/conflicting-outcome conflict (plan §7). Freezes the item (UNDER_INVESTIGATION)
-- until an operator resolves it with mandatory evidence - never auto-resolved, never auto-reversed.
CREATE TABLE remittance_duplicate_payment_exceptions (
    id                      BIGSERIAL PRIMARY KEY,
    item_id                 BIGINT NOT NULL REFERENCES remittance_items(id),
    triggering_attempt_id   BIGINT NOT NULL REFERENCES remittance_item_attempts(id),
    triggering_outcome_id   BIGINT NOT NULL REFERENCES remittance_item_attempt_outcomes(id),
    detected_at             TIMESTAMPTZ NOT NULL DEFAULT now(),
    status                  VARCHAR(30) NOT NULL DEFAULT 'OPEN'
                                CHECK (status IN ('OPEN', 'RESOLVED_SINGLE_PAYMENT', 'RESOLVED_DOUBLE_PAYMENT')),
    resolved_by             BIGINT REFERENCES employees(id),
    resolved_at             TIMESTAMPTZ,
    resolution_evidence     TEXT
);
CREATE INDEX idx_remittance_dup_exceptions_item ON remittance_duplicate_payment_exceptions (item_id);

-- Frozen expected payable population for one PayrollBatch (plan §10) - captured once, under the
-- PayrollBatch pessimistic lock, at the moment the first PAYROLL_NET item is allocated against it.
-- Immutable once written; PayrollBatchComputationService must refuse to recompute a batch while its
-- snapshot exists and is incomplete (enforced in that service, not here).
CREATE TABLE remittance_payroll_batch_snapshots (
    payroll_batch_id   BIGINT PRIMARY KEY REFERENCES payroll_batches(id),
    frozen_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    frozen_by          BIGINT NOT NULL REFERENCES employees(id),
    total_records      INT NOT NULL
);

CREATE TABLE remittance_payroll_batch_snapshot_records (
    snapshot_payroll_batch_id       BIGINT NOT NULL REFERENCES remittance_payroll_batch_snapshots(payroll_batch_id),
    payroll_monthly_record_tran_id  BIGINT NOT NULL REFERENCES payroll_monthly_records(tran_id),
    PRIMARY KEY (snapshot_payroll_batch_id, payroll_monthly_record_tran_id)
);

-- Audit trail, mirroring employee_cea_claim_actions/travel_claim_actions's shape: written inline
-- inside the same transaction as every state transition (allocate, authorize, return, bank-submit,
-- outcome-recorded, finalize, resubmit/re-prepare, release, reversal/recovery, bank-file export).
CREATE TABLE remittance_actions (
    id                    BIGSERIAL PRIMARY KEY,
    batch_id              BIGINT REFERENCES remittance_batches(id),
    item_id               BIGINT REFERENCES remittance_items(id),
    action_type           VARCHAR(40) NOT NULL,
    actor_employee_id     BIGINT NOT NULL REFERENCES employees(id),
    actor_employee_code   VARCHAR(50) NOT NULL,
    actor_full_name       VARCHAR(150) NOT NULL,
    from_status           VARCHAR(30),
    to_status             VARCHAR(30),
    remarks               TEXT,
    source_reference      VARCHAR(200),
    payment_reference     VARCHAR(120),
    acted_at              TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_remittance_actions_batch ON remittance_actions (batch_id);
CREATE INDEX idx_remittance_actions_item ON remittance_actions (item_id);
