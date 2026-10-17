-- V171: LTC-6 — Sanction Ledger
--
-- Immutable sanction snapshot created atomically when an HR officer sanctions
-- an LTC and the corresponding entitlement is consumed. Covers all data fields
-- required for future LTC-4/5 integration without implementing those modules.
--
-- NOT applied to operational jcihrms.
-- Flyway head after this migration: V171.
-- ============================================================================

-- ---- Permissions for LTC-6 sanction ledger --------------------------------

INSERT INTO permissions (code, description) VALUES
    ('LTC_SANCTION_VIEW',
     'View LTC sanction records and sanction history for any employee.'),
    ('LTC_SANCTION_CREATE',
     'Create a new LTC sanction (sanctionAndConsume): atomically records the sanction and consumes the entitlement.')
ON CONFLICT (code) DO NOTHING;

INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('HR_ADMIN_PERS', 'LTC_SANCTION_VIEW'),
    ('HR_ADMIN_PERS', 'LTC_SANCTION_CREATE'),
    ('HR_ADMIN',      'LTC_SANCTION_VIEW'),
    ('HR_ADMIN',      'LTC_SANCTION_CREATE'),
    ('AUDITOR',       'LTC_SANCTION_VIEW'),
    ('DIRECTOR',      'LTC_SANCTION_VIEW'),
    ('CMD',           'LTC_SANCTION_VIEW')
ON CONFLICT DO NOTHING;

-- ---- Sanction sequence for human-readable reference generation ------------

CREATE SEQUENCE IF NOT EXISTS ltc_sanction_ref_seq START 1 INCREMENT 1;

-- ---- Sanction ledger (immutable after INSERT) ----------------------------

CREATE TABLE ltc_sanction_ledger (
    id                            BIGSERIAL     PRIMARY KEY,

    -- Unique, human-readable sanction reference (e.g. "LTC/2026/10/000001")
    sanction_reference            VARCHAR(60)   NOT NULL,

    -- Consumed entitlement FK
    entitlement_id                BIGINT        NOT NULL
        REFERENCES ltc_entitlement_ledger(id) ON DELETE RESTRICT,

    -- Employee FK (denormalized for query convenience; authoritative copy in snapshot)
    employee_id                   BIGINT        NOT NULL
        REFERENCES employees(id) ON DELETE RESTRICT,

    -- Snapshots (immutable at sanction time; authoritative copies of state)
    employee_snapshot             JSONB         NOT NULL,
    entitlement_snapshot          JSONB         NOT NULL,

    -- Entitlement basis (denormalized for query/audit without parsing snapshot)
    regime                        VARCHAR(20)   NOT NULL,
    entitlement_type              VARCHAR(30)   NOT NULL,
    block_start_year              INTEGER,
    block_end_year                INTEGER,
    sub_block_start_year          INTEGER,
    sub_block_end_year            INTEGER,
    fresh_recruit_service_year    INTEGER,
    is_carry_forward              BOOLEAN       NOT NULL DEFAULT FALSE,

    -- LTC-1 rule snapshot at sanction time
    ltc1_rule_code                VARCHAR(60),
    ltc1_rule_version             INTEGER,
    ltc1_source_classification    VARCHAR(30),

    -- Home Town / source details
    home_town                     VARCHAR(500),
    home_town_source              VARCHAR(40),

    -- Journey details (inputs from LTC-3/LTC-4 caller; stored for future integration)
    journey_from                  VARCHAR(300),
    journey_to                    VARCHAR(300),
    journey_start_date            DATE,
    journey_end_date              DATE,
    traveller_count               INTEGER,
    travellers_snapshot           JSONB,

    -- ALMS leave fields (for future LTC-4/5 integration; optional at sanction time)
    alms_leave_type               VARCHAR(60),
    alms_leave_days               INTEGER,

    -- TA/DA entitlement fields (for future LTC-8; optional at sanction time)
    ta_entitlement_class          VARCHAR(20),
    da_entitlement_days           INTEGER,

    -- Authority snapshots
    recommending_authority_id     BIGINT,
    recommending_authority_name   VARCHAR(300),
    recommending_authority_snapshot JSONB,
    sanctioning_authority_id      BIGINT,
    sanctioning_authority_name    VARCHAR(300),
    sanctioning_authority_snapshot JSONB,

    -- Sanction instant (IST; set atomically in sanctionAndConsume)
    sanctioned_at                 TIMESTAMP     NOT NULL,

    -- Idempotency key (caller-supplied; prevents duplicate sanction on retry)
    idempotency_key               TEXT          NOT NULL,

    -- Optimistic locking (guard against phantom concurrent sanction on same entitlement)
    entitlement_version_at_sanction BIGINT      NOT NULL,

    CONSTRAINT uq_ltc_sanction_reference   UNIQUE (sanction_reference),
    CONSTRAINT uq_ltc_sanction_idempotency UNIQUE (idempotency_key),
    CONSTRAINT uq_ltc_sanction_entitlement UNIQUE (entitlement_id),
    CONSTRAINT ck_ltc_sanction_regime
        CHECK (regime IN ('ORDINARY', 'FRESH_RECRUIT')),
    CONSTRAINT ck_ltc_sanction_type
        CHECK (entitlement_type IN ('HOME_TOWN', 'ANYWHERE_IN_INDIA'))
);

CREATE INDEX idx_ltc_sanction_employee ON ltc_sanction_ledger (employee_id);
CREATE INDEX idx_ltc_sanction_reference ON ltc_sanction_ledger (sanction_reference);
CREATE INDEX idx_ltc_sanction_entitlement ON ltc_sanction_ledger (entitlement_id);
