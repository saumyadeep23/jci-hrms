-- V213: TA3 - TA/DA & LTC Claims: document evidence, mandatory-document gate inputs, and the
--       above-ceiling declaration ledger over TA1 (travel_claims)/TA2 (travel_claim_calculation_snapshots).
--
-- 1) travel_claim_journey_legs.self_vehicle_mileage_claim - persists the employee portal's existing
--    "Self vehicle" checkbox as its own fact, independent of road_vehicle_type (free text, matched
--    against live tada_road_entitlement master data - never used to infer ownership). Fail-closed
--    default FALSE for every existing/new row; TravelClaimJourneyLegService validates consistency
--    (true only allowed with journey_mode ROAD and road_vehicle_type OWN_TWO_WHEELER/OWN_CAR, and
--    never alongside office_arranged).
-- 2) travel_claim_overnight_stays.claimed_amount - the actual accommodation bill amount, which TA1
--    never captured (it only recorded dates/nights/type). Nullable/additive; does not change TA1's
--    intimation workflow or TA2's accommodation ceiling resolution.
-- 3) travel_claim_documents - evidence linking register. Reuses employee_documents/DocumentUploadService
--    for actual storage (never a parallel document store); each row optionally pins one journey leg or
--    one overnight stay (never both), or neither for claim-level evidence (prior approval, above-ceiling
--    justification, other).
-- 4) travel_claim_da_claim_lines - per-tour-date employee-claimed DA amount. TA2 never captures an
--    employee-claimed DA figure (day_wise_da_detail is system-computed eligibility only); this is the
--    employee-entered counterpart, one row per claim per tour date.
-- 5) travel_claim_above_ceiling_declarations - persisted employee declaration + reason + supporting
--    document whenever a claimed amount (leg fare_amount / stay claimed_amount / DA claim line
--    claimed_amount) exceeds the TA2-resolved ceiling/eligible amount, pinned to the specific
--    calculation snapshot version in effect at declaration time. Status starts PENDING_HR_BILL_VERIFICATION;
--    verification itself is a later phase (TA4).
--
-- No existing column is altered or dropped; no existing data is modified. TRAVEL_CLAIM_SUBMIT (V209)
-- already covers every new employee-portal endpoint below (ownership-scoped, same as journey legs and
-- overnight stays) - no new RBAC permission is required.
--
-- NOT applied to operational jcihrms.
-- Flyway head after this migration: V213.
-- ============================================================================

-- ---- Widen the claimant action-history CHECK constraint for TA3 events -----

ALTER TABLE travel_claim_actions DROP CONSTRAINT ck_travel_claim_action_type;
ALTER TABLE travel_claim_actions ADD CONSTRAINT ck_travel_claim_action_type CHECK (action_type IN (
    'CREATE', 'UPDATE', 'SUBMIT', 'CANCEL',
    'JOURNEY_LEG_ADD', 'JOURNEY_LEG_UPDATE', 'JOURNEY_LEG_REMOVE', 'JOURNEY_LEG_REORDER',
    'OVERNIGHT_STAY_ADD', 'OVERNIGHT_STAY_UPDATE', 'OVERNIGHT_STAY_REMOVE',
    'DOCUMENT_ADD', 'DOCUMENT_REMOVE',
    'DA_CLAIM_LINE_SET', 'DA_CLAIM_LINE_REMOVE',
    'ABOVE_CEILING_DECLARE'
));

-- ---- TA1 leg/stay additive facts -------------------------------------------

ALTER TABLE travel_claim_journey_legs
    ADD COLUMN self_vehicle_mileage_claim BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE travel_claim_overnight_stays
    ADD COLUMN claimed_amount NUMERIC(12,2);

-- ---- Document evidence linking register ------------------------------------

CREATE TABLE travel_claim_documents (
    id                          BIGSERIAL       PRIMARY KEY,

    claim_id                    BIGINT          NOT NULL
        REFERENCES travel_claims(id) ON DELETE RESTRICT,
    employee_document_id        BIGINT          NOT NULL
        REFERENCES employee_documents(id) ON DELETE RESTRICT,

    category                    VARCHAR(40)     NOT NULL,

    leg_id                      BIGINT
        REFERENCES travel_claim_journey_legs(id) ON DELETE CASCADE,
    stay_id                     BIGINT
        REFERENCES travel_claim_overnight_stays(id) ON DELETE CASCADE,

    uploaded_by_employee_id     BIGINT          NOT NULL
        REFERENCES employees(id) ON DELETE RESTRICT,
    uploaded_at                 TIMESTAMP       NOT NULL DEFAULT now(),

    CONSTRAINT ck_travel_claim_document_category CHECK (category IN (
        'TOUR_PRIOR_APPROVAL', 'AIR_TICKET', 'RAIL_TICKET', 'ROAD_TICKET',
        'ACCOMMODATION_BILL', 'LOCAL_CONVEYANCE_RECEIPT', 'ABOVE_CEILING_JUSTIFICATION', 'OTHER'
    )),
    CONSTRAINT ck_travel_claim_document_single_anchor CHECK (leg_id IS NULL OR stay_id IS NULL)
);

CREATE INDEX idx_travel_claim_document_claim ON travel_claim_documents (claim_id);
CREATE INDEX idx_travel_claim_document_leg   ON travel_claim_documents (leg_id);
CREATE INDEX idx_travel_claim_document_stay  ON travel_claim_documents (stay_id);

-- ---- Employee-claimed DA register (per tour date) --------------------------

CREATE TABLE travel_claim_da_claim_lines (
    id                          BIGSERIAL       PRIMARY KEY,

    claim_id                    BIGINT          NOT NULL
        REFERENCES travel_claims(id) ON DELETE RESTRICT,
    tour_date                   DATE            NOT NULL,
    claimed_amount               NUMERIC(12,2)   NOT NULL,

    -- Informational: the latest TA2 snapshot in effect when this line was entered/updated. The
    -- live above-ceiling gate always re-checks against the CURRENT latest snapshot, not this one.
    calculation_snapshot_id     BIGINT
        REFERENCES travel_claim_calculation_snapshots(id) ON DELETE SET NULL,

    created_at                  TIMESTAMP       NOT NULL DEFAULT now(),
    updated_at                  TIMESTAMP       NOT NULL DEFAULT now(),

    CONSTRAINT uq_travel_claim_da_claim_line_date
        UNIQUE (claim_id, tour_date)
);

CREATE INDEX idx_travel_claim_da_claim_line_claim ON travel_claim_da_claim_lines (claim_id);

-- ---- Above-ceiling declarations ---------------------------------------------

CREATE TABLE travel_claim_above_ceiling_declarations (
    id                          BIGSERIAL       PRIMARY KEY,

    claim_id                    BIGINT          NOT NULL
        REFERENCES travel_claims(id) ON DELETE RESTRICT,
    calculation_snapshot_id     BIGINT          NOT NULL
        REFERENCES travel_claim_calculation_snapshots(id) ON DELETE RESTRICT,

    component_type               VARCHAR(20)     NOT NULL,
    leg_id                        BIGINT
        REFERENCES travel_claim_journey_legs(id) ON DELETE CASCADE,
    stay_id                       BIGINT
        REFERENCES travel_claim_overnight_stays(id) ON DELETE CASCADE,
    da_claim_line_id              BIGINT
        REFERENCES travel_claim_da_claim_lines(id) ON DELETE CASCADE,
    tour_date                     DATE,

    claimed_amount                 NUMERIC(12,2)   NOT NULL,
    ceiling_amount                 NUMERIC(12,2)   NOT NULL,
    reason                         TEXT            NOT NULL,
    supporting_document_id         BIGINT          NOT NULL
        REFERENCES travel_claim_documents(id) ON DELETE RESTRICT,

    status                         VARCHAR(30)     NOT NULL DEFAULT 'PENDING_HR_BILL_VERIFICATION',

    declared_by_employee_id        BIGINT          NOT NULL
        REFERENCES employees(id) ON DELETE RESTRICT,
    declared_at                    TIMESTAMP       NOT NULL DEFAULT now(),

    CONSTRAINT ck_travel_claim_above_ceiling_component_type CHECK (component_type IN (
        'JOURNEY_LEG', 'ROAD_LEG', 'ACCOMMODATION_STAY', 'DA_DATE'
    )),
    CONSTRAINT ck_travel_claim_above_ceiling_status CHECK (status IN (
        'PENDING_HR_BILL_VERIFICATION', 'VERIFIED', 'REJECTED'
    ))
);

CREATE INDEX idx_travel_claim_above_ceiling_claim    ON travel_claim_above_ceiling_declarations (claim_id);
CREATE INDEX idx_travel_claim_above_ceiling_snapshot ON travel_claim_above_ceiling_declarations (calculation_snapshot_id);
