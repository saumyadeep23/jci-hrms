-- P4 terminal EL/HPL settlement: statutory ledger boundary on the frozen candidate, first-class Leave Account
-- verification certificate, maker/approver/disbursement trace, distinct terminal ledger links, REVERSED status.
-- Forward-only, generic, no data changes, no leave balances touched.

ALTER TABLE terminal_settlements
    ADD COLUMN prepared_by BIGINT REFERENCES employees(id),
    ADD COLUMN approved_by BIGINT REFERENCES employees(id),
    ADD COLUMN approved_at TIMESTAMPTZ,
    ADD COLUMN boundary_ledger_entry_id BIGINT,
    ADD COLUMN boundary_el_version BIGINT,
    ADD COLUMN boundary_hpl_version BIGINT,
    ADD COLUMN el_ledger_entry_id BIGINT UNIQUE REFERENCES leave_ledger_entries(id),
    ADD COLUMN hpl_ledger_entry_id BIGINT UNIQUE REFERENCES leave_ledger_entries(id),
    ADD COLUMN leave_financial_event_id BIGINT REFERENCES leave_financial_events(id),
    ADD COLUMN service_book_entry_id BIGINT REFERENCES employee_service_book(id),
    ADD COLUMN payment_reference VARCHAR(120),
    ADD COLUMN disbursed_by BIGINT REFERENCES employees(id),
    ADD COLUMN disbursed_at TIMESTAMPTZ,
    ADD COLUMN reversed_at TIMESTAMPTZ,
    ADD COLUMN reversal_reason VARCHAR(500);

-- Aggregate EL + HPL terminal encashment ceiling (DoPT Rule 39). NOT VALID: enforced for every new/updated row without
-- rewriting or failing on historical rows.
ALTER TABLE terminal_settlements
    ADD CONSTRAINT ck_terminal_settlement_aggregate_days CHECK (el_days_encashed + hpl_days_encashed <= 300) NOT VALID;

DO $$
DECLARE c text;
BEGIN
    FOR c IN SELECT conname FROM pg_constraint
             WHERE conrelid = 'terminal_settlements'::regclass AND contype = 'c' AND pg_get_constraintdef(oid) LIKE '%AUDITED%'
    LOOP
        EXECUTE format('ALTER TABLE terminal_settlements DROP CONSTRAINT %I', c);
    END LOOP;
END $$;
ALTER TABLE terminal_settlements ADD CONSTRAINT ck_terminal_settlement_status
    CHECK (status IN ('DRAFT','AUDITED','APPROVED','DISBURSED','REVERSED'));

CREATE TABLE terminal_leave_verification_certificates (
    id BIGSERIAL PRIMARY KEY,
    settlement_id BIGINT NOT NULL REFERENCES terminal_settlements(id),
    employee_id BIGINT NOT NULL REFERENCES employees(id),
    boundary_ledger_entry_id BIGINT,
    boundary_el_version BIGINT,
    boundary_hpl_version BIGINT,
    verified_el_balance NUMERIC(8,4) NOT NULL,
    verified_hpl_balance NUMERIC(8,4) NOT NULL,
    verified_el_days NUMERIC(8,4) NOT NULL,
    verified_hpl_days NUMERIC(8,4) NOT NULL,
    verifier_employee_id BIGINT NOT NULL REFERENCES employees(id),
    verifier_post VARCHAR(200),
    verifier_designation VARCHAR(200),
    competent_verifier_rule VARCHAR(40) NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'VERIFIED',
    verified_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    revoked_at TIMESTAMPTZ,
    revoke_reason VARCHAR(500),
    remarks VARCHAR(1000),
    CONSTRAINT ck_terminal_leave_cert_status CHECK (status IN ('VERIFIED','CONSUMED','REVOKED')),
    CONSTRAINT ck_terminal_leave_cert_rule CHECK (competent_verifier_rule IN ('CONFIGURED','REQUIRES_BUSINESS_CONFIRMATION'))
);
-- at most one live (VERIFIED/CONSUMED) certificate per settlement; revoked ones stay as history
CREATE UNIQUE INDEX uq_terminal_leave_cert_live ON terminal_leave_verification_certificates(settlement_id) WHERE status IN ('VERIFIED','CONSUMED');
CREATE INDEX ix_terminal_leave_cert_employee ON terminal_leave_verification_certificates(employee_id);

-- Historical certificates are immutable/auditable: only the lifecycle status (and revoke metadata) may change; never deleted.
CREATE OR REPLACE FUNCTION protect_terminal_leave_certificate() RETURNS trigger AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'Terminal leave verification certificates are immutable and cannot be deleted';
    END IF;
    IF (NEW.settlement_id, NEW.employee_id, NEW.boundary_ledger_entry_id, NEW.boundary_el_version, NEW.boundary_hpl_version,
        NEW.verified_el_balance, NEW.verified_hpl_balance, NEW.verified_el_days, NEW.verified_hpl_days, NEW.verifier_employee_id,
        NEW.verifier_post, NEW.verifier_designation, NEW.competent_verifier_rule, NEW.verified_at)
       IS DISTINCT FROM
       (OLD.settlement_id, OLD.employee_id, OLD.boundary_ledger_entry_id, OLD.boundary_el_version, OLD.boundary_hpl_version,
        OLD.verified_el_balance, OLD.verified_hpl_balance, OLD.verified_el_days, OLD.verified_hpl_days, OLD.verifier_employee_id,
        OLD.verifier_post, OLD.verifier_designation, OLD.competent_verifier_rule, OLD.verified_at) THEN
        RAISE EXCEPTION 'Terminal leave verification certificate content is immutable';
    END IF;
    IF OLD.status = 'REVOKED' AND NEW.status <> 'REVOKED' THEN
        RAISE EXCEPTION 'A revoked terminal leave verification certificate cannot be reinstated';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER trg_terminal_leave_cert_immutable BEFORE UPDATE OR DELETE ON terminal_leave_verification_certificates
    FOR EACH ROW EXECUTE FUNCTION protect_terminal_leave_certificate();
