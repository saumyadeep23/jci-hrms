-- V170: LTC-2 — Entitlement Ledger Engine
--
-- Creates the persistent entitlement ledger for LTC-2.
-- Derives entitlements from LTC-1 policy/eligibility output.
-- Covers ordinary 4-year block / 2-year sub-block and fresh-recruit occasions 1-8.
-- Carry-forward and expiry via Rule 10 are tracked in-row (no extra entitlement rows).
--
-- NOT applied to operational jcihrms.
-- Flyway head after this migration: V170.
-- ============================================================================

-- ---- Permissions for LTC-2 entitlement management -------------------------

INSERT INTO permissions (code, description) VALUES
    ('LTC_ENTITLEMENT_VIEW',
     'View LTC entitlement summary, history and carry-forward status for any employee.'),
    ('LTC_ENTITLEMENT_MANAGE',
     'Refresh, reserve and release LTC entitlements. HR administrative action.')
ON CONFLICT (code) DO NOTHING;

INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('HR_ADMIN_PERS', 'LTC_ENTITLEMENT_VIEW'),
    ('HR_ADMIN_PERS', 'LTC_ENTITLEMENT_MANAGE'),
    ('HR_ADMIN',      'LTC_ENTITLEMENT_VIEW'),
    ('HR_ADMIN',      'LTC_ENTITLEMENT_MANAGE'),
    ('AUDITOR',       'LTC_ENTITLEMENT_VIEW'),
    ('DIRECTOR',      'LTC_ENTITLEMENT_VIEW'),
    ('CMD',           'LTC_ENTITLEMENT_VIEW')
ON CONFLICT DO NOTHING;

-- ---- Entitlement ledger ---------------------------------------------------

CREATE TABLE ltc_entitlement_ledger (
    id                        BIGSERIAL     PRIMARY KEY,

    -- Employee FK (immutable after insert)
    employee_id               BIGINT        NOT NULL
        REFERENCES employees(id) ON DELETE RESTRICT,

    -- Regime: ORDINARY | FRESH_RECRUIT
    regime                    VARCHAR(20)   NOT NULL,

    -- Entitlement type: HOME_TOWN | ANYWHERE_IN_INDIA
    entitlement_type          VARCHAR(30)   NOT NULL,

    -- Ordinary block context (null for FRESH_RECRUIT)
    block_start_year          INTEGER,
    block_end_year            INTEGER,
    sub_block_start_year      INTEGER,
    sub_block_end_year        INTEGER,

    -- Fresh-recruit context (null for ORDINARY)
    fresh_recruit_service_year INTEGER,

    -- Validity (original = derived from sub-block / service year)
    original_validity_start   DATE          NOT NULL,
    original_validity_end     DATE          NOT NULL,

    -- Carry-forward (Rule 10): set when an AVAILABLE entitlement's sub-block ends
    is_carry_forward          BOOLEAN       NOT NULL DEFAULT FALSE,
    carry_forward_validity_end DATE,

    -- LTC-1 source references (rule snapshot at generation time)
    ltc1_carry_forward_rule_code    VARCHAR(60),
    ltc1_carry_forward_rule_version INTEGER,
    ltc1_evaluation_id              BIGINT
        REFERENCES ltc_eligibility_evaluations(id) ON DELETE SET NULL,

    -- Lifecycle status: AVAILABLE → RESERVED → CONSUMED; EXPIRED from AVAILABLE
    status                    VARCHAR(15)   NOT NULL DEFAULT 'AVAILABLE',

    -- Idempotency: unique per employee + sub-block/occasion + type
    generation_key            TEXT          NOT NULL,

    -- Lifecycle timestamps
    generated_at              TIMESTAMP     NOT NULL DEFAULT now(),
    reserved_at               TIMESTAMP,
    consumed_at               TIMESTAMP,
    expired_at                TIMESTAMP,

    -- Optimistic locking
    version                   BIGINT        NOT NULL DEFAULT 0,

    CONSTRAINT uq_ltc_entitlement_generation_key UNIQUE (generation_key),
    CONSTRAINT ck_ltc_entitlement_status
        CHECK (status IN ('AVAILABLE', 'RESERVED', 'CONSUMED', 'EXPIRED')),
    CONSTRAINT ck_ltc_entitlement_regime
        CHECK (regime IN ('ORDINARY', 'FRESH_RECRUIT')),
    CONSTRAINT ck_ltc_entitlement_type
        CHECK (entitlement_type IN ('HOME_TOWN', 'ANYWHERE_IN_INDIA')),
    CONSTRAINT ck_ltc_entitlement_validity_order
        CHECK (original_validity_end >= original_validity_start),
    CONSTRAINT ck_ltc_entitlement_cf_validity
        CHECK (carry_forward_validity_end IS NULL OR carry_forward_validity_end > original_validity_end),
    CONSTRAINT ck_ltc_entitlement_ordinary_context
        CHECK (regime != 'ORDINARY' OR (block_start_year IS NOT NULL AND sub_block_start_year IS NOT NULL)),
    CONSTRAINT ck_ltc_entitlement_fr_context
        CHECK (regime != 'FRESH_RECRUIT' OR fresh_recruit_service_year IS NOT NULL)
);

CREATE INDEX idx_ltc_entitlement_employee ON ltc_entitlement_ledger (employee_id);
CREATE INDEX idx_ltc_entitlement_employee_status ON ltc_entitlement_ledger (employee_id, status);
CREATE INDEX idx_ltc_entitlement_employee_sub_block ON ltc_entitlement_ledger
    (employee_id, sub_block_start_year) WHERE regime = 'ORDINARY';
