-- Reference catalogue only. Existing entitlement rows, claims and calculations remain unchanged.
-- Higher eligibility_rank means a higher class, within the SAME mode and category only.
-- A NULL rank means that automatic higher/lower comparison has not been approved.
CREATE TABLE travel_class_master (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    journey_mode VARCHAR(20) NOT NULL,
    travel_category VARCHAR(30) NOT NULL,
    class_code VARCHAR(50) NOT NULL,
    class_label VARCHAR(100) NOT NULL,
    eligibility_rank INTEGER,
    display_order INTEGER NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    remarks TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_travel_class_master_code UNIQUE (journey_mode, travel_category, class_code),
    CONSTRAINT uq_travel_class_master_rank UNIQUE (journey_mode, travel_category, eligibility_rank),
    CONSTRAINT ck_travel_class_master_category CHECK (
        (journey_mode = 'RAIL' AND travel_category IN ('SLEEPER', 'CHAIR_CAR'))
        OR (journey_mode = 'AIR' AND travel_category = 'STANDARD')
    ),
    CONSTRAINT ck_travel_class_master_rank CHECK (eligibility_rank IS NULL OR eligibility_rank > 0),
    CONSTRAINT ck_travel_class_master_order CHECK (display_order > 0),
    CONSTRAINT ck_travel_class_master_code CHECK (class_code = UPPER(TRIM(class_code)) AND LENGTH(class_code) > 0),
    CONSTRAINT ck_travel_class_master_label CHECK (LENGTH(TRIM(class_label)) > 0)
);

COMMENT ON TABLE travel_class_master IS
    'Rail and Air travel-class catalogue. Not an entitlement grant; policy/grade entitlement remains separate.';
COMMENT ON COLUMN travel_class_master.eligibility_rank IS
    'Higher number = higher class within the same mode/category. NULL = comparison requires policy confirmation. Never compare display_order.';

INSERT INTO travel_class_master
    (journey_mode, travel_category, class_code, class_label, eligibility_rank, display_order, remarks)
VALUES
    ('RAIL', 'SLEEPER', 'UNRESERVED', 'Unreserved', 1, 10, NULL),
    ('RAIL', 'SLEEPER', 'SL', 'Sleeper (SL)', 2, 20, 'Canonical class code SL; existing claim class SLEEPER requires mapping when integrated.'),
    ('RAIL', 'SLEEPER', '3AC', 'AC III Tier (3AC)', 3, 30, NULL),
    ('RAIL', 'SLEEPER', '2AC', 'AC II Tier (2AC)', 4, 40, NULL),
    ('RAIL', 'SLEEPER', '1AC', 'AC First Class (1AC)', 5, 50, NULL),
    ('RAIL', 'CHAIR_CAR', 'UNRESERVED', 'Unreserved', 1, 10, NULL),
    ('RAIL', 'CHAIR_CAR', '2S', 'Second Sitting (2S)', 2, 20, NULL),
    ('RAIL', 'CHAIR_CAR', 'CC', 'AC Chair Car (CC)', 3, 30, NULL),
    ('RAIL', 'CHAIR_CAR', 'EV', 'Vistadome (EV)', NULL, 40, 'Eligibility ranking requires JCI policy confirmation; display order is not a hierarchy.'),
    ('RAIL', 'CHAIR_CAR', 'EC', 'Executive Chair Car (EC)', NULL, 50, 'Eligibility ranking requires JCI policy confirmation; display order is not a hierarchy.'),
    ('AIR', 'STANDARD', 'ECONOMY', 'Economy Class', 1, 10, NULL),
    ('AIR', 'STANDARD', 'PREMIUM_ECONOMY', 'Premium Economy', 2, 20, NULL),
    ('AIR', 'STANDARD', 'BUSINESS', 'Business Class', 3, 30, NULL),
    ('AIR', 'STANDARD', 'FIRST', 'First Class', 4, 40, NULL);
