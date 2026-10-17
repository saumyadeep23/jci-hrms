-- V122 - Historical Leave balance reconciliation: source register, take-on dating, governed lifecycle, audit and permissions.
-- Lifecycle: LEGACY -> RECONCILIATION_REQUIRED -> VERIFIED -> UNIFIED_ACTIVE (no shortcut). A missing historical balance stays NULL (UNKNOWN is never ZERO).

-- 1. Source register, take-on date and maker / checker / activation provenance.
ALTER TABLE leave_balance_reconciliations
    ADD COLUMN source_type             VARCHAR(40),
    ADD COLUMN source_reference        VARCHAR(255),
    ADD COLUMN source_period           VARCHAR(60),
    ADD COLUMN take_on_as_of_date      DATE,
    ADD COLUMN source_document_ref     VARCHAR(255),
    ADD COLUMN imported_at             TIMESTAMPTZ,
    ADD COLUMN imported_by_employee_id BIGINT REFERENCES employees(id),
    ADD COLUMN certified_at            TIMESTAMPTZ,
    ADD COLUMN activated_at            TIMESTAMPTZ,
    ADD COLUMN activated_by_employee_id BIGINT REFERENCES employees(id);

ALTER TABLE leave_balance_reconciliations ADD CONSTRAINT ck_leave_reconciliation_source_type
    CHECK (source_type IS NULL OR source_type IN ('LEGACY_HRMS','MANUAL_LEAVE_CARD','SERVICE_BOOK','CERTIFIED_HR_STATEMENT','OPENING_BALANCE_REGISTER','OTHER_AUTHORIZED_SOURCE'));

-- 2. Status vocabulary. The column stays a varchar (Hibernate @Enumerated STRING); the V106/V107 CHECKs are replaced, never left to reject the new states.
ALTER TABLE leave_balance_reconciliations DROP CONSTRAINT ck_leave_reconciliation_status;
ALTER TABLE leave_balance_reconciliations DROP CONSTRAINT ck_leave_reconciliation_verified;
ALTER TABLE leave_balance_reconciliations ALTER COLUMN status TYPE VARCHAR(30);

UPDATE leave_balance_reconciliations SET status = CASE status
    WHEN 'PENDING'      THEN 'RECONCILIATION_REQUIRED'
    WHEN 'RECONCILED'   THEN 'RECONCILIATION_REQUIRED'
    WHEN 'EXCEPTION'    THEN 'RECONCILIATION_REQUIRED'
    WHEN 'VERIFIED'     THEN 'VERIFIED'
    WHEN 'MIGRATED'     THEN 'UNIFIED_ACTIVE'
    ELSE 'LEGACY' END;

ALTER TABLE leave_balance_reconciliations
    ADD CONSTRAINT ck_leave_reconciliation_status CHECK (status IN ('LEGACY','RECONCILIATION_REQUIRED','VERIFIED','UNIFIED_ACTIVE')),
    ADD CONSTRAINT ck_leave_reconciliation_verified CHECK (status NOT IN ('VERIFIED','UNIFIED_ACTIVE') OR (verified_at IS NOT NULL AND proposed_opening_balance IS NOT NULL)),
    -- a certification made through this workflow always carries the take-on date and an independent checker (rows from before V122 have certified_at NULL)
    ADD CONSTRAINT ck_leave_reconciliation_take_on CHECK (certified_at IS NULL OR take_on_as_of_date IS NOT NULL),
    ADD CONSTRAINT ck_leave_reconciliation_maker_checker CHECK (certified_at IS NULL OR (prepared_by_employee_id IS NOT NULL AND verified_by_employee_id IS NOT NULL AND verified_by_employee_id <> prepared_by_employee_id)),
    ADD CONSTRAINT ck_leave_reconciliation_activation CHECK (activated_at IS NULL OR (status = 'UNIFIED_ACTIVE' AND opening_ledger_entry_id IS NOT NULL AND activated_by_employee_id IS NOT NULL));

-- one take-on ledger posting can belong to exactly one reconciliation
CREATE UNIQUE INDEX uq_leave_reconciliation_opening_entry ON leave_balance_reconciliations(opening_ledger_entry_id) WHERE opening_ledger_entry_id IS NOT NULL;

-- 3. Append-only audit of every governed transition.
CREATE TABLE leave_reconciliation_audit (
    id                  BIGSERIAL PRIMARY KEY,
    reconciliation_id   BIGINT       NOT NULL REFERENCES leave_balance_reconciliations(id),
    action              VARCHAR(40)  NOT NULL,
    previous_status     VARCHAR(30),
    new_status          VARCHAR(30)  NOT NULL,
    actor_employee_id   BIGINT       REFERENCES employees(id),
    action_at           TIMESTAMPTZ  NOT NULL DEFAULT now(),
    certified_value     NUMERIC(8,4),
    take_on_as_of_date  DATE,
    reason              VARCHAR(500)
);
CREATE INDEX ix_lra_reconciliation ON leave_reconciliation_audit(reconciliation_id, action_at);
CREATE OR REPLACE FUNCTION leave_reconciliation_audit_protect() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'LEAVE_RECONCILIATION_AUDIT_IMMUTABLE: a reconciliation audit event cannot be changed or deleted';
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER trg_lra_protect BEFORE UPDATE OR DELETE ON leave_reconciliation_audit FOR EACH ROW EXECUTE FUNCTION leave_reconciliation_audit_protect();

-- 4. Permissions. Maker prepares / imports, checker verifies / activates; SYSTEM_ADMIN / SUPER_ADMIN receive none.
INSERT INTO permissions(code, description) VALUES
 ('LEAVE_RECONCILIATION_VIEW',     'View historical Leave balance reconciliation status, sources and audit'),
 ('LEAVE_RECONCILIATION_PREPARE',  'Prepare and bulk-import historical Leave balance reconciliations (maker)'),
 ('LEAVE_RECONCILIATION_VERIFY',   'Certify or return a historical Leave balance reconciliation (checker, never the preparer)'),
 ('LEAVE_RECONCILIATION_ACTIVATE', 'Activate a certified reconciliation as the migration take-on in the Leave ledger')
ON CONFLICT (code) DO NOTHING;
INSERT INTO role_permissions(role_code, permission_code) VALUES
 ('HR_MAKER_PERS', 'LEAVE_RECONCILIATION_VIEW'), ('HR_MAKER_PERS', 'LEAVE_RECONCILIATION_PREPARE'),
 ('HR_ADMIN_PERS', 'LEAVE_RECONCILIATION_VIEW'), ('HR_ADMIN_PERS', 'LEAVE_RECONCILIATION_VERIFY'), ('HR_ADMIN_PERS', 'LEAVE_RECONCILIATION_ACTIVATE')
ON CONFLICT DO NOTHING;
