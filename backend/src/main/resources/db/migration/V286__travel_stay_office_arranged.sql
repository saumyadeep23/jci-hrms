ALTER TABLE travel_claim_overnight_stays
    ADD COLUMN office_arranged BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE travel_claim_overnight_stays
    ADD CONSTRAINT ck_travel_stay_office_reimbursement CHECK (
        NOT office_arranged OR claimed_amount IS NULL OR claimed_amount = 0
    );
COMMENT ON COLUMN travel_claim_overnight_stays.office_arranged IS
    'Accommodation arranged/paid by office: itinerary retained, employee accommodation reimbursement is zero.';
