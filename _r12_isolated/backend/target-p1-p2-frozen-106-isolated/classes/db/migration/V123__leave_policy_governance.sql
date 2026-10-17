-- V123 - Gate B: controlled Rules & Configuration administration for the V118 leave-policy rule table.
-- V118 (leave_category_rules = the effective-dated, versioned rule store; leave_applications.policy_rule_id / policy_snapshot = the historical binding) is REUSED, not replaced:
-- a governed change is a maker PROPOSAL; on an independent checker's approval it becomes a NEW rule version (ACTIVE, effective_from in the future) and the previous head is closed
-- the day before. Rejected / pending proposals never touch leave_category_rules, so the single resolver (LeavePolicyRepository.effectiveRules) needs no change.
-- Forward-only; no employee, organisational or environment specific data.

-- 1. Version-uniqueness for category-less rules (UNIQUE(leave_type_id, employment_category, version) does not bind NULL categories).
CREATE UNIQUE INDEX uq_lcr_version_any_category ON leave_category_rules(leave_type_id, version) WHERE employment_category IS NULL;

-- 2. Defence in depth on the governed numeric parameters. NOT VALID: enforced for every new / changed row without re-judging rows written by earlier migrations.
ALTER TABLE leave_category_rules ADD CONSTRAINT ck_lcr_governed_nonnegative CHECK (
    COALESCE(min_service_months, 0) >= 0 AND COALESCE(max_age_years, 0) >= 0 AND COALESCE(min_spell_days, 0) >= 0 AND COALESCE(max_spell_days, 0) >= 0
    AND COALESCE(min_spell_months, 0) >= 0 AND COALESCE(max_spell_months, 0) >= 0 AND COALESCE(annual_limit_days, 0) >= 0 AND COALESCE(career_limit_days, 0) >= 0
    AND COALESCE(max_spells_per_year, 0) >= 0 AND COALESCE(max_spells_career, 0) >= 0 AND COALESCE(min_advance_days, 0) >= 0 AND COALESCE(entitlement_days, 0) >= 0) NOT VALID;
ALTER TABLE leave_category_rules ADD CONSTRAINT ck_lcr_governed_spell_order CHECK (
    (min_spell_days IS NULL OR max_spell_days IS NULL OR min_spell_days <= max_spell_days)
    AND (min_spell_months IS NULL OR max_spell_months IS NULL OR min_spell_months <= max_spell_months)) NOT VALID;

-- 3. A rule version is history. After insert only its lifecycle may move: ACTIVE -> RETIRED, and effective_to may be set ONCE (closing the period when a successor is approved).
CREATE OR REPLACE FUNCTION leave_category_rules_protect() RETURNS trigger AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'LEAVE_RULE_VERSION_IMMUTABLE: a leave policy rule version cannot be deleted';
    END IF;
    IF (to_jsonb(NEW) - 'status' - 'effective_to') IS DISTINCT FROM (to_jsonb(OLD) - 'status' - 'effective_to') THEN
        RAISE EXCEPTION 'LEAVE_RULE_VERSION_IMMUTABLE: the values of a leave policy rule version cannot be edited; propose a new version';
    END IF;
    IF OLD.status = 'RETIRED' AND NEW.status <> 'RETIRED' THEN
        RAISE EXCEPTION 'LEAVE_RULE_VERSION_IMMUTABLE: a retired leave policy rule version cannot be reactivated';
    END IF;
    IF OLD.effective_to IS NOT NULL AND NEW.effective_to IS DISTINCT FROM OLD.effective_to THEN
        RAISE EXCEPTION 'LEAVE_RULE_VERSION_IMMUTABLE: the effective period of a closed leave policy rule version cannot be changed';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER trg_lcrule_version_protect BEFORE UPDATE OR DELETE ON leave_category_rules FOR EACH ROW EXECUTE FUNCTION leave_category_rules_protect();

CREATE OR REPLACE FUNCTION leave_category_evidence_requirements_protect() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'LEAVE_RULE_VERSION_IMMUTABLE: the evidence requirements of a leave policy rule version cannot be changed or deleted';
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER trg_lcer_protect BEFORE UPDATE OR DELETE ON leave_category_evidence_requirements FOR EACH ROW EXECUTE FUNCTION leave_category_evidence_requirements_protect();

-- 4. Change proposals (maker-checker). PROPOSED -> APPROVED | REJECTED, one way.
CREATE SEQUENCE leave_policy_change_ref_seq;
CREATE TABLE leave_policy_change_proposals (
    id                   BIGSERIAL PRIMARY KEY,
    proposal_ref         VARCHAR(40)   NOT NULL UNIQUE,
    rule_key             VARCHAR(80)   NOT NULL,
    leave_type_id        BIGINT        NOT NULL REFERENCES leave_types(id),
    employment_category  VARCHAR(20),
    base_rule_id         BIGINT        NOT NULL REFERENCES leave_category_rules(id),
    base_version         INTEGER       NOT NULL,
    proposed_version     INTEGER       NOT NULL,
    proposed_changes     JSONB         NOT NULL,
    previous_values      JSONB         NOT NULL,
    effective_from       DATE          NOT NULL,
    status               VARCHAR(10)   NOT NULL DEFAULT 'PROPOSED',
    reason               VARCHAR(1000) NOT NULL,
    reference            VARCHAR(255)  NOT NULL,
    maker_employee_id    BIGINT        NOT NULL REFERENCES employees(id),
    proposed_at          TIMESTAMPTZ   NOT NULL DEFAULT now(),
    checker_employee_id  BIGINT        REFERENCES employees(id),
    decided_at           TIMESTAMPTZ,
    decision_remarks     VARCHAR(1000),
    resulting_rule_id    BIGINT        UNIQUE REFERENCES leave_category_rules(id),
    CONSTRAINT ck_lpcp_status CHECK (status IN ('PROPOSED','APPROVED','REJECTED')),
    CONSTRAINT ck_lpcp_category CHECK (employment_category IS NULL OR employment_category IN ('REGULAR','CASUAL','CONTRACTUAL','OUTSOURCED')),
    CONSTRAINT ck_lpcp_version CHECK (proposed_version > base_version),
    CONSTRAINT ck_lpcp_reason CHECK (btrim(reason) <> '' AND btrim(reference) <> ''),
    CONSTRAINT ck_lpcp_maker_checker CHECK (checker_employee_id IS NULL OR checker_employee_id <> maker_employee_id),
    CONSTRAINT ck_lpcp_decision CHECK (
        (status = 'PROPOSED' AND checker_employee_id IS NULL AND decided_at IS NULL AND resulting_rule_id IS NULL)
     OR (status = 'REJECTED' AND checker_employee_id IS NOT NULL AND decided_at IS NOT NULL AND resulting_rule_id IS NULL AND decision_remarks IS NOT NULL AND btrim(decision_remarks) <> '')
     OR (status = 'APPROVED' AND checker_employee_id IS NOT NULL AND decided_at IS NOT NULL AND resulting_rule_id IS NOT NULL))
);
-- one open proposal per rule key; one live (open or approved) proposal per target version
CREATE UNIQUE INDEX uq_lpcp_one_open_per_key ON leave_policy_change_proposals(leave_type_id, COALESCE(employment_category, '*')) WHERE status = 'PROPOSED';
CREATE UNIQUE INDEX uq_lpcp_live_version ON leave_policy_change_proposals(leave_type_id, COALESCE(employment_category, '*'), proposed_version) WHERE status IN ('PROPOSED','APPROVED');
CREATE INDEX ix_lpcp_status ON leave_policy_change_proposals(status, proposed_at);
CREATE INDEX ix_lpcp_rule_key ON leave_policy_change_proposals(rule_key, proposed_at);

CREATE OR REPLACE FUNCTION leave_policy_change_proposals_protect() RETURNS trigger AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'LEAVE_POLICY_PROPOSAL_IMMUTABLE: a policy change proposal cannot be deleted';
    END IF;
    IF OLD.status <> 'PROPOSED' THEN
        RAISE EXCEPTION 'LEAVE_POLICY_PROPOSAL_IMMUTABLE: a decided policy change proposal cannot be changed';
    END IF;
    IF (to_jsonb(NEW) - 'status' - 'checker_employee_id' - 'decided_at' - 'decision_remarks' - 'resulting_rule_id')
       IS DISTINCT FROM (to_jsonb(OLD) - 'status' - 'checker_employee_id' - 'decided_at' - 'decision_remarks' - 'resulting_rule_id') THEN
        RAISE EXCEPTION 'LEAVE_POLICY_PROPOSAL_IMMUTABLE: only the decision of a pending proposal can be recorded';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER trg_lpcp_protect BEFORE UPDATE OR DELETE ON leave_policy_change_proposals FOR EACH ROW EXECUTE FUNCTION leave_policy_change_proposals_protect();

-- 5. Append-only audit of every governed configuration event (proposal, approval, rejection).
CREATE TABLE leave_policy_change_audit (
    id                   BIGSERIAL PRIMARY KEY,
    proposal_id          BIGINT        NOT NULL REFERENCES leave_policy_change_proposals(id),
    proposal_ref         VARCHAR(40)   NOT NULL,
    rule_key             VARCHAR(80)   NOT NULL,
    category             VARCHAR(30)   NOT NULL DEFAULT 'GOVERNED_CONFIGURATION',
    action               VARCHAR(12)   NOT NULL,
    status_after         VARCHAR(10)   NOT NULL,
    previous_version     INTEGER       NOT NULL,
    new_version          INTEGER       NOT NULL,
    previous_snapshot    JSONB         NOT NULL,
    new_snapshot         JSONB         NOT NULL,
    changed_fields       JSONB         NOT NULL,
    effective_from       DATE          NOT NULL,
    maker_employee_id    BIGINT        NOT NULL REFERENCES employees(id),
    proposed_at          TIMESTAMPTZ   NOT NULL,
    checker_employee_id  BIGINT        REFERENCES employees(id),
    action_at            TIMESTAMPTZ   NOT NULL DEFAULT now(),
    reason               VARCHAR(1000),
    reference            VARCHAR(255),
    scope                VARCHAR(80)   NOT NULL,
    correlation_id       VARCHAR(64)   NOT NULL,
    CONSTRAINT ck_lpca_action CHECK (action IN ('PROPOSED','APPROVED','REJECTED'))
);
CREATE INDEX ix_lpca_proposal ON leave_policy_change_audit(proposal_id, action_at);
CREATE INDEX ix_lpca_rule_key ON leave_policy_change_audit(rule_key, action_at);
CREATE OR REPLACE FUNCTION leave_policy_change_audit_protect() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'LEAVE_POLICY_AUDIT_IMMUTABLE: a policy change audit event cannot be changed or deleted';
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER trg_lpca_protect BEFORE UPDATE OR DELETE ON leave_policy_change_audit FOR EACH ROW EXECUTE FUNCTION leave_policy_change_audit_protect();

-- 6. Permissions. HR maker proposes; HR admin (checker) approves / rejects. SYSTEM_ADMIN / SUPER_ADMIN receive none: technical administration is not HR policy authority.
INSERT INTO permissions(code, description) VALUES
 ('LEAVE_POLICY_VIEW',    'View the governed Leave policy configuration, its version history, proposals and audit'),
 ('LEAVE_POLICY_PROPOSE', 'Preview and propose a change to a governed Leave policy parameter (maker, never the approver of the same proposal)'),
 ('LEAVE_POLICY_APPROVE', 'Approve or reject a proposed change to a governed Leave policy parameter (checker, never the proposer)')
ON CONFLICT (code) DO NOTHING;
INSERT INTO role_permissions(role_code, permission_code) VALUES
 ('HR_MAKER_PERS', 'LEAVE_POLICY_VIEW'), ('HR_MAKER_PERS', 'LEAVE_POLICY_PROPOSE'),
 ('HR_ADMIN_PERS', 'LEAVE_POLICY_VIEW'), ('HR_ADMIN_PERS', 'LEAVE_POLICY_APPROVE')
ON CONFLICT DO NOTHING;
