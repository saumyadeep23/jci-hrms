-- V177: LTC multi-modal journey legs + ROAD mode support
--
-- Status: NOT YET APPLIED to the operational jcihrms database.
--
-- Purpose:
--   1. One LTC application may involve multiple modes of transport in a single trip
--      (e.g. AIR then RAIL then ROAD then AIR). Introduces a 1:N journey-leg model —
--      ltc_journey_legs — as the authoritative itinerary. ltc_applications.journey_mode/
--      travel_category (single-valued) are left in place for backward compatibility with the
--      frozen single-leg workflow and existing sanction/report consumers; they are populated
--      from the first/last leg as a convenience summary when legs are used, never removed.
--   2. Extends the existing authoritative tada_journey_entitlement table (V175) so ROAD becomes
--      a resolvable mode alongside AIR/RAIL/WATER. No ROAD admissibility/class rows are seeded —
--      "existing authoritative road entitlement configuration" does not yet exist in this
--      repository, and this migration deliberately does not invent mileage/class data for it.
--      Resolution for ROAD legs returns NOT_CONFIGURED (fail-closed, same as any other mode with
--      no configured rows) until an authorised TA/DA admin loads real rows.
--
-- Flyway head after this migration: V177.
-- ============================================================================

-- ---- 1. ROAD as a resolvable tada_journey_entitlement mode --------------------

ALTER TABLE tada_journey_entitlement DROP CONSTRAINT IF EXISTS chk_tada_journey_mode;
ALTER TABLE tada_journey_entitlement ADD CONSTRAINT chk_tada_journey_mode
    CHECK (journey_mode IN ('AIR', 'RAIL', 'ROAD', 'WATER'));

ALTER TABLE tada_journey_entitlement DROP CONSTRAINT IF EXISTS chk_tada_travel_category;
ALTER TABLE tada_journey_entitlement ADD CONSTRAINT chk_tada_travel_category
    CHECK (
        (journey_mode = 'RAIL' AND travel_category IN ('CONVENTIONAL', 'CHAIR_CAR'))
        OR (journey_mode IN ('AIR', 'WATER', 'ROAD') AND travel_category = 'STANDARD')
    );

-- ---- 2. Journey legs -----------------------------------------------------------

CREATE TABLE ltc_journey_legs (
    id                       BIGSERIAL     PRIMARY KEY,

    application_id           BIGINT        NOT NULL
        REFERENCES ltc_applications(id) ON DELETE CASCADE,

    sequence_no              INTEGER       NOT NULL,

    from_place               VARCHAR(300)  NOT NULL,
    to_place                 VARCHAR(300)  NOT NULL,
    journey_date             DATE          NOT NULL,

    -- AIR | RAIL | ROAD | WATER
    journey_mode             VARCHAR(20)   NOT NULL,
    -- STANDARD (AIR/WATER/ROAD) | CONVENTIONAL/CHAIR_CAR (RAIL)
    travel_category          VARCHAR(30)   NOT NULL,

    -- Resolved TA/DA entitlement snapshot — re-resolved whenever this leg (and only this leg)
    -- changes, and re-resolved once more (frozen thereafter) immediately before sanction.
    resolution_state         VARCHAR(20),
    resolved_class_code      VARCHAR(50),
    resolved_class_label     VARCHAR(100),
    resolved_policy_code     VARCHAR(60),
    resolved_policy_version  INTEGER,
    resolved_at              TIMESTAMP,

    created_at               TIMESTAMP     NOT NULL DEFAULT now(),
    updated_at               TIMESTAMP     NOT NULL DEFAULT now(),

    CONSTRAINT uq_ltc_journey_leg_sequence UNIQUE (application_id, sequence_no),
    CONSTRAINT ck_ltc_journey_leg_mode CHECK (journey_mode IN ('AIR', 'RAIL', 'ROAD', 'WATER')),
    CONSTRAINT ck_ltc_journey_leg_category CHECK (
        (journey_mode = 'RAIL' AND travel_category IN ('CONVENTIONAL', 'CHAIR_CAR'))
        OR (journey_mode IN ('AIR', 'WATER', 'ROAD') AND travel_category = 'STANDARD')
    )
);

CREATE INDEX idx_ltc_journey_leg_application ON ltc_journey_legs (application_id, sequence_no);
