-- PIMS P6 - Master Data Governance: domain-wise migrated-data verification (take-on), permanent
-- verified baseline lock, evidence links and exception/discrepancy register.
--
-- Additive and forward-only: no existing table is altered and no employee data is touched.
-- Absence of a pims_domain_verifications row means the domain is PENDING - migration/import alone
-- never implies HR verification.

CREATE TABLE pims_domain_verifications (
    id                   BIGSERIAL    PRIMARY KEY,
    employee_id          BIGINT       NOT NULL REFERENCES employees (id),
    domain               VARCHAR(30)  NOT NULL,
    state                VARCHAR(20)  NOT NULL DEFAULT 'IN_PROGRESS',
    nil_declared         BOOLEAN      NOT NULL DEFAULT FALSE,
    draft_remarks        TEXT,
    started_by           BIGINT       NOT NULL REFERENCES employees (id),
    started_at           TIMESTAMPTZ  NOT NULL DEFAULT now(),
    last_activity_by     BIGINT       REFERENCES employees (id),
    last_activity_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    verified_by          BIGINT       REFERENCES employees (id),
    verified_at          TIMESTAMPTZ,
    verification_remarks TEXT,
    created_at           TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at           TIMESTAMPTZ  NOT NULL DEFAULT now(),
    version              BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT uq_pims_domain_verification UNIQUE (employee_id, domain),
    CONSTRAINT ck_pims_dv_domain CHECK (domain IN
        ('PERSONAL_BIODATA','ADDRESS','SOCIAL_STATUTORY','BANK','QUALIFICATION','PAST_SERVICE','FAMILY_NOMINEE','SERVICE_POSTING')),
    CONSTRAINT ck_pims_dv_state CHECK (state IN ('IN_PROGRESS','VERIFIED_LOCKED')),
    CONSTRAINT ck_pims_dv_locked_has_verifier CHECK (state <> 'VERIFIED_LOCKED' OR (verified_by IS NOT NULL AND verified_at IS NOT NULL))
);
CREATE INDEX ix_pims_dv_state ON pims_domain_verifications (state, domain);
CREATE INDEX ix_pims_dv_verified_at ON pims_domain_verifications (verified_at) WHERE state = 'VERIFIED_LOCKED';

-- VERIFIED_LOCKED is permanent: there is deliberately no unlock path. Any exceptional-correction process
-- is a separately authorised, not-yet-approved business process (BCR) and would need its own forward migration.
CREATE OR REPLACE FUNCTION pims_domain_verification_lock_guard() RETURNS trigger AS $$
BEGIN
    IF OLD.state = 'VERIFIED_LOCKED' THEN
        RAISE EXCEPTION 'PIMS verified-locked baseline (employee %, domain %) is permanently protected', OLD.employee_id, OLD.domain
            USING ERRCODE = 'integrity_constraint_violation';
    END IF;
    IF TG_OP = 'DELETE' THEN
        RETURN OLD;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_pims_domain_verification_lock_guard
    BEFORE UPDATE OR DELETE ON pims_domain_verifications
    FOR EACH ROW EXECUTE FUNCTION pims_domain_verification_lock_guard();

-- Evidence links reference canonical e-Personal File documents; the document binary/metadata is never copied
-- and its own (independent) documentary verification state is never touched by PIMS verification.
CREATE TABLE pims_verification_evidence_links (
    id              BIGSERIAL    PRIMARY KEY,
    verification_id BIGINT       NOT NULL REFERENCES pims_domain_verifications (id),
    document_id     BIGINT       NOT NULL REFERENCES employee_documents (id),
    linked_by       BIGINT       NOT NULL REFERENCES employees (id),
    linked_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    unlinked_by     BIGINT       REFERENCES employees (id),
    unlinked_at     TIMESTAMPTZ,
    CONSTRAINT ck_pims_evidence_unlink_pair CHECK ((unlinked_by IS NULL) = (unlinked_at IS NULL))
);
CREATE UNIQUE INDEX uq_pims_evidence_active_link ON pims_verification_evidence_links (verification_id, document_id) WHERE unlinked_at IS NULL;
CREATE INDEX ix_pims_evidence_document ON pims_verification_evidence_links (document_id);

-- Evidence linked to a locked baseline can no longer be unlinked or rewritten.
CREATE OR REPLACE FUNCTION pims_evidence_link_lock_guard() RETURNS trigger AS $$
BEGIN
    IF EXISTS (SELECT 1 FROM pims_domain_verifications v WHERE v.id = OLD.verification_id AND v.state = 'VERIFIED_LOCKED') THEN
        RAISE EXCEPTION 'Evidence linked to a verified-locked PIMS baseline is permanently protected'
            USING ERRCODE = 'integrity_constraint_violation';
    END IF;
    IF TG_OP = 'DELETE' THEN
        RETURN OLD;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_pims_evidence_link_lock_guard
    BEFORE UPDATE OR DELETE ON pims_verification_evidence_links
    FOR EACH ROW EXECUTE FUNCTION pims_evidence_link_lock_guard();

-- HR-raised validation exceptions and employee-reported discrepancies. Descriptions are free text and must
-- never contain raw identity numbers (enforced in the service).
CREATE TABLE pims_verification_issues (
    id                 BIGSERIAL    PRIMARY KEY,
    employee_id        BIGINT       NOT NULL REFERENCES employees (id),
    domain             VARCHAR(30)  NOT NULL,
    source             VARCHAR(24)  NOT NULL,
    field_code         VARCHAR(60),
    description        VARCHAR(1000) NOT NULL,
    status             VARCHAR(12)  NOT NULL DEFAULT 'OPEN',
    raised_by          BIGINT       NOT NULL REFERENCES employees (id),
    raised_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    resolved_by        BIGINT       REFERENCES employees (id),
    resolved_at        TIMESTAMPTZ,
    resolution_remarks VARCHAR(1000),
    version            BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT ck_pims_issue_domain CHECK (domain IN
        ('PERSONAL_BIODATA','ADDRESS','SOCIAL_STATUTORY','BANK','QUALIFICATION','PAST_SERVICE','FAMILY_NOMINEE','SERVICE_POSTING')),
    CONSTRAINT ck_pims_issue_source CHECK (source IN ('HR_REVIEW','EMPLOYEE_DISCREPANCY')),
    CONSTRAINT ck_pims_issue_status CHECK (status IN ('OPEN','RESOLVED')),
    CONSTRAINT ck_pims_issue_resolved CHECK (status <> 'RESOLVED' OR (resolved_by IS NOT NULL AND resolved_at IS NOT NULL AND resolution_remarks IS NOT NULL))
);
CREATE INDEX ix_pims_issue_employee_domain ON pims_verification_issues (employee_id, domain, status);
CREATE INDEX ix_pims_issue_open ON pims_verification_issues (status, raised_at) WHERE status = 'OPEN';

-- Configurable (not hard-coded) per-domain verification rules. Every value below is a PLACEHOLDER DEFAULT
-- pending JCI business confirmation (mandatory evidence by domain, verifier/checker separation).
CREATE TABLE pims_verification_domain_config (
    domain                    VARCHAR(30) PRIMARY KEY,
    active                    BOOLEAN     NOT NULL DEFAULT TRUE,
    evidence_required         BOOLEAN     NOT NULL DEFAULT FALSE,
    distinct_verifier_required BOOLEAN    NOT NULL DEFAULT FALSE,
    updated_by                BIGINT      REFERENCES employees (id),
    updated_at                TIMESTAMPTZ NOT NULL DEFAULT now(),
    version                   BIGINT      NOT NULL DEFAULT 0,
    CONSTRAINT ck_pims_dc_domain CHECK (domain IN
        ('PERSONAL_BIODATA','ADDRESS','SOCIAL_STATUTORY','BANK','QUALIFICATION','PAST_SERVICE','FAMILY_NOMINEE','SERVICE_POSTING'))
);
INSERT INTO pims_verification_domain_config (domain) VALUES
    ('PERSONAL_BIODATA'),('ADDRESS'),('SOCIAL_STATUTORY'),('BANK'),('QUALIFICATION'),('PAST_SERVICE'),('FAMILY_NOMINEE'),('SERVICE_POSTING');

-- Explicit business permissions. No role receives any of them automatically (in particular not SYSTEM_ADMIN /
-- SUPER_ADMIN / legacy HR_ADMIN): each is granted through a scoped user_role_assignment once JCI confirms the
-- HR verifier role assignment (BCR - see docs/pims/P6_MASTER_DATA_GOVERNANCE_IMPLEMENTATION_REPORT.md).
INSERT INTO permissions (code, description) VALUES
    ('PIMS_DATA_VERIFY_VIEW',    'View the PIMS Data Verification workspace and dashboard in assigned personnel scope'),
    ('PIMS_DATA_VERIFY_PREPARE', 'Start take-on, save drafts, link evidence and raise/resolve exceptions for PIMS data verification in assigned personnel scope'),
    ('PIMS_DATA_VERIFY_LOCK',    'Verify and permanently lock a PIMS data domain in assigned personnel scope'),
    ('PIMS_DATA_VERIFY_CONFIG',  'Configure PIMS data-verification domain rules (organisation-wide, ALL_JCI scope)')
ON CONFLICT (code) DO NOTHING;
