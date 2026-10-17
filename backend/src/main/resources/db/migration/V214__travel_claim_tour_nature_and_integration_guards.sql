-- TA1/TA2 corrective integration: tour nature belongs to the claim, not a leg.
-- Legacy leg values remain untouched as historical facts.
ALTER TABLE travel_claims ADD COLUMN tour_nature VARCHAR(20);
ALTER TABLE travel_claims ADD CONSTRAINT ck_travel_claim_tour_nature
    CHECK (tour_nature IS NULL OR tour_nature IN ('LOCAL_TOUR', 'OUTSTATION'));
