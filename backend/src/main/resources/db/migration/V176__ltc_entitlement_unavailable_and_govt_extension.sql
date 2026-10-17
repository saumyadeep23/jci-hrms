-- V176: LTC-2 corrections — Government extension wiring + administrative UNAVAILABLE status
--
-- Status: NOT YET APPLIED to the operational jcihrms database.
--
-- Purpose:
--   1. Adds columns so an APPROVED ltc_govt_notifications row (already existed as a register/
--      audit feature since V174 but was never consulted by the entitlement engine) can extend
--      an entitlement row's effective validity, distinctly from ordinary Rule-10 carry-forward.
--      The original block identity (block_start_year/block_end_year) is never altered by an
--      extension — only validity dates change.
--   2. Adds UNAVAILABLE as a fifth entitlement status: administratively disabled by authorised
--      HR (LTC_ENTITLEMENT_MANAGE) while retaining the row and its history. Distinct from EXPIRED
--      (lawful validity ended) and from RESERVED/CONSUMED (committed to a process).
--   3. Adds a reason column for the most recent administrative status-change (Mark Unavailable /
--      Restore), surfaced automatically via the existing generic audit_logs framework because
--      LtcEntitlementLedger now implements Auditable — no duplicate audit table is created.
--   4. Adds the generic Home Town metropolitan-area exclusion mechanism: a new LtcRuleType
--      (HOME_TOWN_METRO_EXCLUSION, manageable through the existing ltc_policy_rules maker-checker
--      admin) and an empty locality->metro-area master table. No real-world locality/metro-area
--      data is seeded here — that is authoritative policy data this migration deliberately does
--      NOT invent; it must be entered by an authorised policy admin before any employee's Home
--      Town resolves a metro-area exclusion.
--
-- Flyway head after this migration: V176.
-- ============================================================================

-- ---- 1. Government extension columns on the entitlement ledger ------------

ALTER TABLE ltc_entitlement_ledger
    ADD COLUMN govt_extension_notification_ref VARCHAR(60),
    ADD COLUMN govt_extension_validity_end     DATE;

ALTER TABLE ltc_entitlement_ledger
    ADD CONSTRAINT ck_ltc_entitlement_govt_ext_validity
        CHECK (govt_extension_validity_end IS NULL OR govt_extension_validity_end > original_validity_end);

-- ---- 2. UNAVAILABLE status + administrative columns -----------------------

ALTER TABLE ltc_entitlement_ledger
    ADD COLUMN unavailable_at           TIMESTAMP,
    ADD COLUMN restored_at              TIMESTAMP,
    ADD COLUMN last_status_change_reason VARCHAR(500);

ALTER TABLE ltc_entitlement_ledger DROP CONSTRAINT ck_ltc_entitlement_status;
ALTER TABLE ltc_entitlement_ledger ADD CONSTRAINT ck_ltc_entitlement_status
    CHECK (status IN ('AVAILABLE', 'RESERVED', 'CONSUMED', 'EXPIRED', 'UNAVAILABLE'));

-- ---- 3. Home Town metropolitan-area exclusion: generic rule type ----------

ALTER TABLE ltc_policy_rules DROP CONSTRAINT ck_ltc_rule_type;
ALTER TABLE ltc_policy_rules ADD CONSTRAINT ck_ltc_rule_type CHECK (rule_type IN (
    'SERVICE_QUALIFICATION', 'FRESH_RECRUIT_REGIME', 'BLOCK_DEFINITION',
    'HOME_TOWN_REGIME', 'ANYWHERE_IN_INDIA_REGIME', 'CARRY_FORWARD',
    'ADVANCE_WINDOW', 'ADVANCE_SANCTION', 'EL_ENCASHMENT_OVERRIDE',
    'JOURNEY_ELIGIBILITY', 'SPECIAL_DISPENSATION_FRAMEWORK',
    'FRESH_RECRUIT_OCCASION_PATTERN', 'HOME_TOWN_METRO_EXCLUSION', 'OTHER'
));

-- ---- 4. Home Town metropolitan-area locality master (empty by design) -----
--
-- Maps a normalized locality (town/city + district + state) to a metro-area code.
-- The HOME_TOWN_METRO_EXCLUSION rule's parameters JSON (e.g.
-- {"excluded_metro_area_codes": ["KOLKATA_METRO"]}) is evaluated against the metro_area_code
-- this table resolves for the employee's declared/fallback Home Town. No rows are seeded.

CREATE TABLE ltc_metro_area_localities (
    id                  BIGSERIAL     PRIMARY KEY,
    locality_normalized VARCHAR(150)  NOT NULL,
    district            VARCHAR(100),
    state               VARCHAR(100)  NOT NULL,
    metro_area_code     VARCHAR(40)   NOT NULL,
    metro_area_name     VARCHAR(150)  NOT NULL,
    source_reference    VARCHAR(300),
    created_at          TIMESTAMP     NOT NULL DEFAULT now(),
    CONSTRAINT uq_ltc_metro_area_locality UNIQUE (locality_normalized, state)
);

CREATE INDEX idx_ltc_metro_area_locality_code ON ltc_metro_area_localities (metro_area_code);
