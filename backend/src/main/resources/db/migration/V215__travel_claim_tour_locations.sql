-- TA1/TA2 destination master integration. Existing PgAdmin-managed reference tables are adopted
-- verbatim for clean Flyway installs; IF NOT EXISTS preserves existing reference data.
CREATE TABLE IF NOT EXISTS hra_categories (
    category_id INT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    category_code VARCHAR(5) NOT NULL UNIQUE,
    base_hra_percentage DECIMAL(5,2) NOT NULL,
    current_hra_percentage DECIMAL(5,2) NOT NULL,
    description VARCHAR(100)
);

CREATE TABLE IF NOT EXISTS city_categories (
    city_id INT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    city_name VARCHAR(100) NOT NULL,
    is_urban_agglomeration BOOLEAN DEFAULT FALSE,
    state_code VARCHAR(100) NOT NULL,
    category_id INT NOT NULL,
    CONSTRAINT fk_cities_state FOREIGN KEY (state_code) REFERENCES state_master(state_code) ON DELETE CASCADE,
    CONSTRAINT fk_cities_category FOREIGN KEY (category_id) REFERENCES hra_categories(category_id) ON DELETE RESTRICT
);

CREATE TABLE travel_claim_tour_locations (
    id BIGSERIAL PRIMARY KEY,
    claim_id BIGINT NOT NULL REFERENCES travel_claims(id) ON DELETE RESTRICT,
    city_id INT NOT NULL REFERENCES city_categories(city_id) ON DELETE RESTRICT,
    sequence_no INTEGER NOT NULL,
    arrival_date_time TIMESTAMP NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    updated_at TIMESTAMP NOT NULL DEFAULT now(),
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_travel_claim_tour_location_sequence UNIQUE (claim_id, sequence_no)
);
CREATE INDEX ix_travel_claim_tour_location_claim ON travel_claim_tour_locations(claim_id);

ALTER TABLE travel_claim_journey_legs ADD COLUMN tour_location_id BIGINT
    REFERENCES travel_claim_tour_locations(id) ON DELETE RESTRICT;
ALTER TABLE travel_claim_overnight_stays ADD COLUMN tour_location_id BIGINT
    REFERENCES travel_claim_tour_locations(id) ON DELETE RESTRICT;
CREATE INDEX ix_travel_claim_leg_location ON travel_claim_journey_legs(tour_location_id);
CREATE INDEX ix_travel_claim_stay_location ON travel_claim_overnight_stays(tour_location_id);
