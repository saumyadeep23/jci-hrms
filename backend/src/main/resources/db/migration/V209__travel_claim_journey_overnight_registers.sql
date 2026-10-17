-- V209: TA1 — TA/DA & LTC Claims: TA/DA guided-submission claim, Journey Event Log
--       (Step 1A) and Overnight Stay Intimation register (Step 1B).
--
-- New, additive aggregate (travel_claims / travel_claim_journey_legs /
-- travel_claim_overnight_stays / travel_claim_actions) - deliberately separate from the
-- existing tada_claims (tied to tour_requests, the native tour-approval workflow) and from
-- ltc_applications (the mature LTC pipeline, unchanged and reused as-is for LTC-type claims
-- in the same unified employee area). No existing table is altered.
--
-- Only the employee-portal subset of the target workflow is reachable yet: DRAFT, SUBMITTED,
-- CANCELLED. RETURNED_FOR_CORRECTION / HR_VERIFIED / HR_APPROVED / HR_REJECTED (Bill Section
-- workbench) and FINANCIALLY_APPROVED / FINANCIALLY_REJECTED (Finance approval) are reserved
-- status values added to the CHECK constraint by later phases (TA4/TA5) as their transitions
-- are implemented - mirrors how V173 widened ck_ltc_application_status for LTC-7.
--
-- NOT applied to operational jcihrms.
-- Flyway head after this migration: V209.
-- ============================================================================

-- ---- Permissions ---------------------------------------------------------

INSERT INTO permissions (code, description) VALUES
    ('TRAVEL_CLAIM_SUBMIT',
     'Create, edit, submit, cancel and view own TA/DA claims (SELF scope) in the TA/DA & LTC Claims employee portal.')
ON CONFLICT (code) DO NOTHING;

INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('USER', 'TRAVEL_CLAIM_SUBMIT')
ON CONFLICT DO NOTHING;

-- ---- Sequences -----------------------------------------------------------

CREATE SEQUENCE IF NOT EXISTS travel_claim_ref_seq START 1 INCREMENT 1;

-- ---- Claims table ----------------------------------------------------------

CREATE TABLE travel_claims (
    id                          BIGSERIAL       PRIMARY KEY,

    -- Human-readable reference (e.g. "TADA-CLAIM/2026/10/000001"), set at first submit
    claim_ref                   VARCHAR(60),

    employee_id                 BIGINT          NOT NULL
        REFERENCES employees(id) ON DELETE RESTRICT,
    employee_code                VARCHAR(20)     NOT NULL,

    status                      VARCHAR(30)     NOT NULL DEFAULT 'DRAFT',

    -- Prior approval capture - stands in for the native tour-approval workflow, which is
    -- intentionally out of scope. Mandatory document upload is added in a later phase.
    prior_approval_reference    VARCHAR(100),
    prior_approval_date         DATE,

    purpose                     TEXT,
    approval_particulars        TEXT,

    -- Approved tour period bounds; journey legs and overnight stays validate against these.
    tour_start_date              DATE,
    tour_end_date                DATE,

    -- Derived summary, synced from journey legs
    travel_mode                  VARCHAR(30),
    from_station                 VARCHAR(300),
    to_station                   VARCHAR(300),

    advance_received             NUMERIC(12,2),
    claim_remarks                TEXT,

    submit_idempotency_key       TEXT,

    created_at                   TIMESTAMP       NOT NULL DEFAULT now(),
    submitted_at                 TIMESTAMP,

    version                      BIGINT          NOT NULL DEFAULT 0,

    CONSTRAINT uq_travel_claim_ref
        UNIQUE (claim_ref),
    CONSTRAINT uq_travel_claim_submit_idempotency
        UNIQUE (submit_idempotency_key),
    CONSTRAINT ck_travel_claim_status CHECK (status IN (
        'DRAFT', 'SUBMITTED', 'CANCELLED'
    ))
);

CREATE INDEX idx_travel_claim_employee      ON travel_claims (employee_id);
CREATE INDEX idx_travel_claim_employee_code ON travel_claims (employee_code);
CREATE INDEX idx_travel_claim_status        ON travel_claims (status);

-- ---- Journey Event Log (Step 1A) -------------------------------------------

CREATE TABLE travel_claim_journey_legs (
    id                            BIGSERIAL       PRIMARY KEY,

    claim_id                     BIGINT          NOT NULL
        REFERENCES travel_claims(id) ON DELETE RESTRICT,
    sequence_no                  INTEGER         NOT NULL,

    departure_station            VARCHAR(300)    NOT NULL,
    departure_date                DATE            NOT NULL,
    departure_time                TIME,

    arrival_station               VARCHAR(300)    NOT NULL,
    arrival_date                  DATE            NOT NULL,
    arrival_time                  TIME,

    journey_mode                  VARCHAR(20)     NOT NULL,
    travel_class                  VARCHAR(100),
    distance_km                   NUMERIC(10,2),
    ticket_or_receipt_number      VARCHAR(100),
    fare_amount                   NUMERIC(12,2),
    ordinary_road_mileage_rate    NUMERIC(10,2),
    admissible_road_mileage_rate  NUMERIC(10,2),
    rail_connected                BOOLEAN,

    office_arranged                BOOLEAN         NOT NULL DEFAULT FALSE,
    non_reimbursable_reason        TEXT,

    out_of_tour_exception          BOOLEAN         NOT NULL DEFAULT FALSE,
    out_of_tour_exception_reason   TEXT,

    purpose                        TEXT,
    remarks                        TEXT,

    created_at                     TIMESTAMP       NOT NULL DEFAULT now(),
    updated_at                     TIMESTAMP       NOT NULL DEFAULT now(),

    CONSTRAINT uq_travel_claim_leg_sequence
        UNIQUE (claim_id, sequence_no),
    CONSTRAINT ck_travel_claim_leg_mode CHECK (journey_mode IN (
        'AIR', 'RAIL', 'ROAD', 'WATER', 'OFFICE_ARRANGED'
    ))
);

CREATE INDEX idx_travel_claim_leg_claim ON travel_claim_journey_legs (claim_id);

-- ---- Overnight Stay Intimation register (Step 1B) --------------------------

CREATE TABLE travel_claim_overnight_stays (
    id                            BIGSERIAL       PRIMARY KEY,

    claim_id                      BIGINT          NOT NULL
        REFERENCES travel_claims(id) ON DELETE RESTRICT,
    sequence_no                   INTEGER         NOT NULL,

    stay_date                     DATE            NOT NULL,
    city_or_location               VARCHAR(300)    NOT NULL,
    hotel_or_guest_house_name      VARCHAR(300),

    check_in_date_time             TIMESTAMP       NOT NULL,
    check_out_date_time            TIMESTAMP       NOT NULL,
    number_of_nights               INTEGER         NOT NULL,

    accommodation_type             VARCHAR(30)     NOT NULL,
    intimation_reference           VARCHAR(100),

    out_of_tour_exception          BOOLEAN         NOT NULL DEFAULT FALSE,
    out_of_tour_exception_reason    TEXT,

    remarks                        TEXT,

    created_at                      TIMESTAMP       NOT NULL DEFAULT now(),
    updated_at                      TIMESTAMP       NOT NULL DEFAULT now(),

    CONSTRAINT uq_travel_claim_stay_sequence
        UNIQUE (claim_id, sequence_no),
    CONSTRAINT ck_travel_claim_stay_accommodation_type CHECK (accommodation_type IN (
        'HOTEL', 'GUEST_HOUSE', 'OFFICIAL_ACCOMMODATION', 'OTHER'
    ))
);

CREATE INDEX idx_travel_claim_stay_claim ON travel_claim_overnight_stays (claim_id);

-- ---- Immutable workflow action history (employee-facing event timeline) ---

CREATE TABLE travel_claim_actions (
    id                      BIGSERIAL       PRIMARY KEY,

    claim_id                 BIGINT          NOT NULL
        REFERENCES travel_claims(id) ON DELETE RESTRICT,

    action_type              VARCHAR(30)     NOT NULL,

    actor_employee_id         BIGINT          NOT NULL
        REFERENCES employees(id) ON DELETE RESTRICT,
    actor_employee_code       VARCHAR(20)     NOT NULL,

    from_status               VARCHAR(30),
    to_status                 VARCHAR(30),

    action_reason             TEXT,
    supplementary_data        JSONB,

    acted_at                  TIMESTAMP       NOT NULL DEFAULT now(),

    CONSTRAINT ck_travel_claim_action_type CHECK (action_type IN (
        'CREATE', 'UPDATE', 'SUBMIT', 'CANCEL',
        'JOURNEY_LEG_ADD', 'JOURNEY_LEG_UPDATE', 'JOURNEY_LEG_REMOVE', 'JOURNEY_LEG_REORDER',
        'OVERNIGHT_STAY_ADD', 'OVERNIGHT_STAY_UPDATE', 'OVERNIGHT_STAY_REMOVE'
    ))
);

CREATE INDEX idx_travel_claim_action_claim ON travel_claim_actions (claim_id);
CREATE INDEX idx_travel_claim_action_actor ON travel_claim_actions (actor_employee_id);
