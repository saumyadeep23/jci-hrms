-- Release 13: R&P Seniority and Representation Governance.
-- Organisation-wide seniority registers per approved unit, provisional/final immutable versions,
-- employee representations, independent final approval, immutable audit.
-- No existing column, constraint, or index is modified.

CREATE EXTENSION IF NOT EXISTS pgcrypto;

-- ── Main register per approved seniority unit ──────────────────────────────
CREATE TABLE seniority_registers (
    id                          BIGSERIAL PRIMARY KEY,
    unit_code                   VARCHAR(60) NOT NULL UNIQUE,
    cadre_code                  VARCHAR(50) NOT NULL,
    grade_code                  VARCHAR(50),
    description                 VARCHAR(300) NOT NULL,
    separation_rule_reference   VARCHAR(300),
    representation_period_days  INTEGER,
    extension_authority_role    VARCHAR(80),
    status                      VARCHAR(40) NOT NULL DEFAULT 'DRAFT',
    representation_deadline     TIMESTAMPTZ,
    provisional_version_id      UUID,
    final_version_id            UUID,
    prepared_by                 VARCHAR(100),
    prepared_by_role            VARCHAR(80),
    provisional_published_by    VARCHAR(100),
    provisional_published_by_role VARCHAR(80),
    provisional_published_at    TIMESTAMPTZ,
    approved_by                 VARCHAR(100),
    approved_by_role            VARCHAR(80),
    approved_at                 TIMESTAMPTZ,
    final_published_by          VARCHAR(100),
    final_published_by_role     VARCHAR(80),
    final_published_at          TIMESTAMPTZ,
    created_by                  VARCHAR(100) NOT NULL,
    created_at                  TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at                  TIMESTAMPTZ NOT NULL DEFAULT now(),
    version                     BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT ck_seniority_register_status CHECK (status IN (
        'DRAFT','PROVISIONAL_PUBLISHED','REPRESENTATIONS_CLOSED','APPROVED','FINAL_PUBLISHED','SUPERSEDED'))
);
CREATE INDEX ix_seniority_register_status ON seniority_registers(status);
CREATE INDEX ix_seniority_register_cadre  ON seniority_registers(cadre_code);

-- ── Immutable versioned snapshots ──────────────────────────────────────────
CREATE TABLE seniority_register_versions (
    id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    register_id      BIGINT NOT NULL REFERENCES seniority_registers(id),
    version_type     VARCHAR(20) NOT NULL,
    version_number   INTEGER NOT NULL,
    order_reference  VARCHAR(300),
    predecessor_id   UUID REFERENCES seniority_register_versions(id),
    published_by     VARCHAR(100) NOT NULL,
    published_by_role VARCHAR(80) NOT NULL,
    published_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    snapshot_hash    VARCHAR(128),
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_seniority_version_type CHECK (version_type IN ('PROVISIONAL','FINAL'))
);
CREATE UNIQUE INDEX uq_seniority_register_version_number
    ON seniority_register_versions(register_id, version_type, version_number);
CREATE INDEX ix_seniority_version_register ON seniority_register_versions(register_id);

-- Back-fill the FK from seniority_registers after versions table exists
ALTER TABLE seniority_registers
    ADD FOREIGN KEY (provisional_version_id) REFERENCES seniority_register_versions(id) DEFERRABLE INITIALLY DEFERRED;
ALTER TABLE seniority_registers
    ADD FOREIGN KEY (final_version_id) REFERENCES seniority_register_versions(id) DEFERRABLE INITIALLY DEFERRED;

-- ── Mutable draft entries (before any publication) ─────────────────────────
CREATE TABLE seniority_draft_entries (
    id                         BIGSERIAL PRIMARY KEY,
    register_id                BIGINT NOT NULL REFERENCES seniority_registers(id),
    employee_id                BIGINT NOT NULL REFERENCES employees(id),
    seniority_rank             INTEGER NOT NULL,
    appointment_type           VARCHAR(30) NOT NULL,
    regular_appointment_date   DATE NOT NULL,
    selection_order_reference  VARCHAR(300),
    select_list_reference      VARCHAR(300),
    feeder_seniority_rank      INTEGER,
    eligibility_status         VARCHAR(20) NOT NULL DEFAULT 'ELIGIBLE',
    exclusion_reason           VARCHAR(200),
    remarks                    TEXT,
    created_by                 VARCHAR(100) NOT NULL,
    updated_by                 VARCHAR(100),
    created_at                 TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at                 TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (register_id, employee_id),
    UNIQUE (register_id, seniority_rank),
    CONSTRAINT ck_seniority_draft_appointment_type CHECK (
        appointment_type IN ('DIRECT_RECRUITMENT','PROMOTION')),
    CONSTRAINT ck_seniority_draft_eligibility CHECK (
        eligibility_status IN ('ELIGIBLE','EXCLUDED'))
);
CREATE INDEX ix_seniority_draft_entries_register ON seniority_draft_entries(register_id, seniority_rank);

-- ── Immutable version entries (snapshot at publication) ────────────────────
CREATE TABLE seniority_version_entries (
    id                         BIGSERIAL PRIMARY KEY,
    version_id                 UUID NOT NULL REFERENCES seniority_register_versions(id),
    employee_id                BIGINT NOT NULL REFERENCES employees(id),
    seniority_rank             INTEGER NOT NULL,
    appointment_type           VARCHAR(30) NOT NULL,
    regular_appointment_date   DATE NOT NULL,
    selection_order_reference  VARCHAR(300),
    select_list_reference      VARCHAR(300),
    feeder_seniority_rank      INTEGER,
    eligibility_status         VARCHAR(20) NOT NULL DEFAULT 'ELIGIBLE',
    exclusion_reason           VARCHAR(200),
    remarks                    TEXT,
    snapshot_json              JSONB NOT NULL DEFAULT '{}',
    created_at                 TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (version_id, employee_id),
    UNIQUE (version_id, seniority_rank),
    CONSTRAINT ck_seniority_version_entry_type CHECK (
        appointment_type IN ('DIRECT_RECRUITMENT','PROMOTION')),
    CONSTRAINT ck_seniority_version_entry_eligibility CHECK (
        eligibility_status IN ('ELIGIBLE','EXCLUDED'))
);
CREATE INDEX ix_seniority_version_entries_version ON seniority_version_entries(version_id, seniority_rank);
CREATE INDEX ix_seniority_version_entries_employee ON seniority_version_entries(employee_id);

-- ── Employee representations on own entry in a provisional version ─────────
CREATE TABLE seniority_representations (
    id                   BIGSERIAL PRIMARY KEY,
    version_id           UUID NOT NULL REFERENCES seniority_register_versions(id),
    version_entry_id     BIGINT NOT NULL REFERENCES seniority_version_entries(id),
    employee_id          BIGINT NOT NULL REFERENCES employees(id),
    claim                TEXT NOT NULL,
    status               VARCHAR(20) NOT NULL DEFAULT 'SUBMITTED',
    decided_by           VARCHAR(100),
    decided_by_role      VARCHAR(80),
    decided_at           TIMESTAMPTZ,
    decision_remarks     TEXT,
    corrected_entry_json JSONB,
    submitted_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_at           TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (version_id, employee_id),
    CONSTRAINT ck_seniority_representation_status CHECK (
        status IN ('SUBMITTED','ACCEPTED','REJECTED','RETURNED'))
);
CREATE INDEX ix_seniority_representations_version ON seniority_representations(version_id, status);

-- Trigger enforces own-entry rule (PostgreSQL CHECK cannot contain subqueries)
CREATE OR REPLACE FUNCTION trg_seniority_representation_own_entry()
RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.employee_id != (SELECT employee_id FROM seniority_version_entries WHERE id = NEW.version_entry_id) THEN
        RAISE EXCEPTION 'Employees may only submit representations on their own seniority entry';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER trg_seniority_rep_own_entry
    BEFORE INSERT OR UPDATE ON seniority_representations
    FOR EACH ROW EXECUTE FUNCTION trg_seniority_representation_own_entry();

-- ── Immutable audit log ────────────────────────────────────────────────────
CREATE TABLE seniority_register_audit (
    id              BIGSERIAL PRIMARY KEY,
    register_id     BIGINT NOT NULL REFERENCES seniority_registers(id),
    version_id      UUID REFERENCES seniority_register_versions(id),
    action          VARCHAR(60) NOT NULL,
    actor           VARCHAR(100) NOT NULL,
    actor_role      VARCHAR(80) NOT NULL,
    occurred_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    before_snapshot TEXT NOT NULL DEFAULT '{}',
    after_snapshot  TEXT NOT NULL DEFAULT '{}',
    remarks         TEXT,
    order_reference VARCHAR(300)
);
CREATE INDEX ix_seniority_audit_register_timeline ON seniority_register_audit(register_id, occurred_at);

-- ── Extension records ─────────────────────────────────────────────────────
CREATE TABLE seniority_register_extensions (
    id               BIGSERIAL PRIMARY KEY,
    register_id      BIGINT NOT NULL REFERENCES seniority_registers(id),
    old_deadline     TIMESTAMPTZ NOT NULL,
    new_deadline     TIMESTAMPTZ NOT NULL,
    authorized_by    VARCHAR(100) NOT NULL,
    authorized_by_role VARCHAR(80) NOT NULL,
    authorized_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    reason           TEXT NOT NULL,
    order_reference  VARCHAR(300),
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX ix_seniority_extensions_register ON seniority_register_extensions(register_id);

-- ── Permissions ────────────────────────────────────────────────────────────
INSERT INTO permissions(code, description) VALUES
    ('SENIORITY_VIEW',                 'View seniority registers, versions, entries and audit.'),
    ('SENIORITY_PREPARE',              'Prepare and edit seniority register draft entries.'),
    ('SENIORITY_PUBLISH_PROVISIONAL',  'Publish provisional seniority register snapshot.'),
    ('SENIORITY_DECIDE_REPRESENTATION','Decide employee representations and publish final register.'),
    ('SENIORITY_FINAL_APPROVE',        'Give independent final approval of a seniority register.'),
    ('SENIORITY_EXTEND',               'Extend the representation period deadline.')
ON CONFLICT (code) DO NOTHING;

INSERT INTO role_permissions(role_code, permission_code) VALUES
    ('HR_MAKER_PERS','SENIORITY_VIEW'),
    ('HR_MAKER_PERS','SENIORITY_PREPARE'),
    ('HR_ADMIN_PERS','SENIORITY_VIEW'),
    ('HR_ADMIN_PERS','SENIORITY_PUBLISH_PROVISIONAL'),
    ('HR_ADMIN_PERS','SENIORITY_DECIDE_REPRESENTATION'),
    ('HR_ADMIN_PERS','SENIORITY_EXTEND'),
    ('HR_ADMIN',    'SENIORITY_VIEW'),
    ('HR_ADMIN',    'SENIORITY_FINAL_APPROVE'),
    ('AUDITOR',     'SENIORITY_VIEW'),
    ('DIRECTOR',    'SENIORITY_VIEW'),
    ('CMD',         'SENIORITY_VIEW')
ON CONFLICT DO NOTHING;
