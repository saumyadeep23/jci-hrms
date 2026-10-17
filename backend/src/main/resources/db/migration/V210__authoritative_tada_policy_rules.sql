-- V210 captures the authoritative TA/DA policy tables first created through pgAdmin.
-- IF NOT EXISTS preserves populated installations; no policy data is seeded or replaced.
CREATE TABLE IF NOT EXISTS tada_da_duration_slab (
 id BIGSERIAL PRIMARY KEY, policy_id BIGINT NOT NULL REFERENCES tada_policy(id) ON DELETE RESTRICT,
 applicable_to VARCHAR(20) NOT NULL DEFAULT 'BOTH', min_minutes INTEGER, min_inclusive BOOLEAN NOT NULL DEFAULT true,
 max_minutes INTEGER, max_inclusive BOOLEAN NOT NULL DEFAULT false, rate_percent NUMERIC(5,2) NOT NULL,
 source_condition VARCHAR(250) NOT NULL, active BOOLEAN NOT NULL DEFAULT true, created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 CONSTRAINT chk_tada_duration_applicable CHECK (applicable_to IN ('OUTSTATION','LOCAL_TOUR','BOTH')),
 CONSTRAINT chk_tada_duration_percent CHECK (rate_percent BETWEEN 0 AND 100));
CREATE INDEX IF NOT EXISTS ix_tada_duration_policy ON tada_da_duration_slab(policy_id);
CREATE TABLE IF NOT EXISTS tada_local_tour_entitlement (
 id BIGSERIAL PRIMARY KEY, policy_id BIGINT NOT NULL REFERENCES tada_policy(id) ON DELETE RESTRICT,
 grade_scale_id BIGINT NOT NULL REFERENCES grade_scale_master(id) ON DELETE RESTRICT, minimum_distance_km NUMERIC(8,2) NOT NULL,
 rate_basis VARCHAR(30) NOT NULL, daily_rate NUMERIC(12,2), conditions TEXT, active BOOLEAN NOT NULL DEFAULT true, created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 CONSTRAINT uq_tada_local UNIQUE(policy_id, grade_scale_id));
CREATE TABLE IF NOT EXISTS tada_outstation_entitlement (
 id BIGSERIAL PRIMARY KEY, policy_id BIGINT NOT NULL REFERENCES tada_policy(id) ON DELETE RESTRICT,
 grade_scale_id BIGINT NOT NULL REFERENCES grade_scale_master(id) ON DELETE RESTRICT, city_category VARCHAR(20) NOT NULL,
 room_rent_basis VARCHAR(30) NOT NULL, room_rent_amount NUMERIC(12,2), da_basis VARCHAR(30) NOT NULL, da_amount NUMERIC(12,2),
 conditions TEXT, active BOOLEAN NOT NULL DEFAULT true, created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 CONSTRAINT uq_tada_outstation UNIQUE(policy_id, grade_scale_id, city_category));
CREATE TABLE IF NOT EXISTS tada_road_entitlement (
 id BIGSERIAL PRIMARY KEY, policy_id BIGINT NOT NULL REFERENCES tada_policy(id) ON DELETE RESTRICT,
 grade_scale_id BIGINT NOT NULL REFERENCES grade_scale_master(id) ON DELETE RESTRICT, vehicle_type VARCHAR(30) NOT NULL,
 admissible BOOLEAN NOT NULL DEFAULT true, fare_basis VARCHAR(30) NOT NULL, rate_per_km NUMERIC(10,2), max_amount NUMERIC(12,2),
 conditions TEXT, active BOOLEAN NOT NULL DEFAULT true, created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 CONSTRAINT uq_tada_road UNIQUE(policy_id, grade_scale_id, vehicle_type));
CREATE INDEX IF NOT EXISTS ix_tada_local_grade ON tada_local_tour_entitlement(grade_scale_id);
CREATE INDEX IF NOT EXISTS ix_tada_outstation_lookup ON tada_outstation_entitlement(policy_id, grade_scale_id, city_category);
CREATE INDEX IF NOT EXISTS ix_tada_road_lookup ON tada_road_entitlement(policy_id, grade_scale_id, vehicle_type);
