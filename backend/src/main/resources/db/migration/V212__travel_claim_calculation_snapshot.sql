-- TA2: TA/DA & LTC Claims - read-only eligibility/calculation layer over TA1's TravelClaim facts.
--
-- 1) Four structured facts added to the Journey Event Log, nullable (existing draft legs predate
--    these columns; completeness is enforced by TravelClaimCalculationService before a leg is usable
--    in TA2 calculation or claim submission, not by a DB constraint). None references a tada_* table
--    or carries a policy-calculated value - TA1 stays independent of policy masters.
-- 2) One structured fact added to the Overnight Stay Intimation register, same nullability rule.
-- 3) travel_claim_calculation_snapshots - one immutable row per recalculation, never overwritten.
-- 4) RBAC permission for the HR Bill read-only "inspect any employee's calculation" view.
--
-- NOT applied to operational jcihrms.
-- Flyway head after this migration: V212.
-- ============================================================================

-- ---- Journey Event Log structured facts -----------------------------------

ALTER TABLE travel_claim_journey_legs
    ADD COLUMN tour_nature VARCHAR(20),
    ADD COLUMN travel_category VARCHAR(30),
    ADD COLUMN road_vehicle_type VARCHAR(30),
    ADD COLUMN tour_location_city_category VARCHAR(20);

ALTER TABLE travel_claim_journey_legs
    ADD CONSTRAINT ck_travel_claim_leg_tour_nature
        CHECK (tour_nature IS NULL OR tour_nature IN ('LOCAL_TOUR', 'OUTSTATION')),
    ADD CONSTRAINT ck_travel_claim_leg_city_category
        CHECK (tour_location_city_category IS NULL OR tour_location_city_category IN ('X_CITY', 'OTHERS'));

-- ---- Overnight Stay Intimation structured fact -----------------------------

ALTER TABLE travel_claim_overnight_stays
    ADD COLUMN tour_location_city_category VARCHAR(20);

ALTER TABLE travel_claim_overnight_stays
    ADD CONSTRAINT ck_travel_claim_stay_city_category
        CHECK (tour_location_city_category IS NULL OR tour_location_city_category IN ('X_CITY', 'OTHERS'));

-- ---- TA2 immutable calculation snapshot ------------------------------------

CREATE TABLE travel_claim_calculation_snapshots (
    id                              BIGSERIAL       PRIMARY KEY,

    claim_id                       BIGINT          NOT NULL
        REFERENCES travel_claims(id) ON DELETE RESTRICT,
    snapshot_version                INTEGER         NOT NULL,

    policy_id                       BIGINT,
    policy_code                     VARCHAR(50),
    policy_version                   INTEGER,
    grade_scale_id                   BIGINT,

    -- Normalized component totals - each populated independently whenever that component resolved
    -- to a real number; never nulled wholesale just because a sibling component is deferred/gapped.
    journey_component_total          NUMERIC(12,2),
    road_component_total             NUMERIC(12,2),
    local_tour_component_total       NUMERIC(12,2),
    accommodation_component_total    NUMERIC(12,2),
    da_component_total               NUMERIC(12,2),
    grand_total                      NUMERIC(12,2),

    -- Four independent, non-exclusive booleans (never one blanket "has gap" flag).
    has_incomplete_input             BOOLEAN         NOT NULL DEFAULT FALSE,
    has_policy_configuration_gap     BOOLEAN         NOT NULL DEFAULT FALSE,
    has_non_admissible_item          BOOLEAN         NOT NULL DEFAULT FALSE,
    has_amount_deferred_to_ta3       BOOLEAN         NOT NULL DEFAULT FALSE,

    -- JSONB-as-text evidence, same pattern as ltc_sanction_ledger.tada_journey_snapshot (V175) -
    -- plain String field against a JSONB column, Jackson-serialized, no Hibernate @Type.
    journey_eligibility_detail       JSONB,
    road_local_tour_detail           JSONB,
    accommodation_detail             JSONB,
    day_wise_da_detail               JSONB,
    employee_context_snapshot        JSONB,
    source_fact_snapshot              JSONB,
    warnings_and_gaps                 JSONB,

    created_at                        TIMESTAMPTZ     NOT NULL DEFAULT now(),
    created_by                        VARCHAR(100)    NOT NULL,

    CONSTRAINT uq_travel_claim_calc_snapshot_version
        UNIQUE (claim_id, snapshot_version)
);

CREATE INDEX idx_travel_claim_calc_snapshot_claim ON travel_claim_calculation_snapshots (claim_id);

-- ---- RBAC: HR Bill read-only inspection of any employee's TA2 calculation -----

INSERT INTO permissions (code, description) VALUES
    ('TRAVEL_CLAIM_CALCULATION_VIEW',
     'View the system-calculated TA/DA eligibility and ceiling breakdown for any employee''s travel claim (read-only, no sanction/financial action).')
ON CONFLICT (code) DO NOTHING;

INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('HR_ADMIN', 'TRAVEL_CLAIM_CALCULATION_VIEW'),
    ('HR_ADMIN_BILL', 'TRAVEL_CLAIM_CALCULATION_VIEW')
ON CONFLICT DO NOTHING;
