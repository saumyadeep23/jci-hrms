ALTER TABLE travel_claim_tour_locations ALTER COLUMN city_id DROP NOT NULL;
ALTER TABLE travel_claim_tour_locations
    ADD COLUMN other_city_name VARCHAR(100),
    ADD COLUMN other_state_code VARCHAR(100) REFERENCES state_master(state_code) ON DELETE RESTRICT,
    ADD COLUMN other_city_class VARCHAR(10),
    ADD CONSTRAINT ck_travel_location_destination CHECK (
        (city_id IS NOT NULL AND other_city_name IS NULL AND other_state_code IS NULL AND other_city_class IS NULL)
        OR
        (city_id IS NULL AND other_city_name IS NOT NULL AND length(trim(other_city_name)) > 0
         AND other_state_code IS NOT NULL AND other_city_class IS NOT NULL AND other_city_class = 'OTHERS')
    );
