ALTER TABLE travel_claim_journey_legs ADD COLUMN actual_fare_claim BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE travel_claim_journey_legs ADD CONSTRAINT ck_travel_road_actual_fare_request CHECK (
    NOT actual_fare_claim OR (journey_mode = 'ROAD' AND road_vehicle_type IN ('TAXI', 'CAR', 'AUTO')
        AND NOT office_arranged AND NOT self_vehicle_mileage_claim AND fare_amount IS NOT NULL AND fare_amount > 0)
);
COMMENT ON COLUMN travel_claim_journey_legs.actual_fare_claim IS
    'Employee requests actual Taxi/Auto fare. Default settlement remains rate ceiling until explicit supported Finance approval.';
