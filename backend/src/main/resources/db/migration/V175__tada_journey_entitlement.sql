-- V175: Consume existing authoritative TA/DA tables without replacing configured data.
-- Clean installs receive empty tables. No policy or entitlement rules are invented.
CREATE TABLE IF NOT EXISTS tada_policy (
 id BIGSERIAL PRIMARY KEY, policy_code VARCHAR(50) NOT NULL UNIQUE,
 policy_name VARCHAR(200) NOT NULL, office_order_no VARCHAR(150) NOT NULL,
 office_order_date DATE NOT NULL, effective_from DATE NOT NULL, effective_to DATE,
 applicable_to VARCHAR(20) NOT NULL DEFAULT 'BOTH', status VARCHAR(20) NOT NULL DEFAULT 'DRAFT',
 remarks TEXT, created_by BIGINT, created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 updated_by BIGINT, updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 approved_by BIGINT, approved_at TIMESTAMPTZ, version BIGINT NOT NULL DEFAULT 0
);
CREATE TABLE IF NOT EXISTS tada_journey_entitlement (
 id BIGSERIAL PRIMARY KEY, policy_id BIGINT NOT NULL REFERENCES tada_policy(id) ON DELETE RESTRICT,
 grade_scale_id BIGINT NOT NULL REFERENCES grade_scale_master(id) ON DELETE RESTRICT,
 journey_mode VARCHAR(20) NOT NULL, travel_category VARCHAR(30) NOT NULL DEFAULT 'STANDARD',
 admissible BOOLEAN NOT NULL DEFAULT false, travel_class_code VARCHAR(50), travel_class_label VARCHAR(100),
 fare_basis VARCHAR(30), fare_limit NUMERIC(12,2), applicable_for_tour BOOLEAN NOT NULL DEFAULT true,
 applicable_for_ltc BOOLEAN NOT NULL DEFAULT true, conditions TEXT, active BOOLEAN NOT NULL DEFAULT true,
 created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 CONSTRAINT uq_tada_journey UNIQUE(policy_id,grade_scale_id,journey_mode,travel_category),
 CONSTRAINT chk_tada_journey_mode CHECK(journey_mode IN ('AIR','RAIL','WATER')),
 CONSTRAINT chk_tada_travel_category CHECK((journey_mode='RAIL' AND travel_category IN ('CONVENTIONAL','CHAIR_CAR')) OR (journey_mode IN ('AIR','WATER') AND travel_category='STANDARD')),
 CONSTRAINT chk_tada_journey_nonadmissible_class CHECK(admissible OR (travel_class_code IS NULL AND travel_class_label IS NULL)),
 CONSTRAINT chk_tada_journey_fare_limit CHECK(fare_limit IS NULL OR fare_limit >= 0)
);
-- IF NOT EXISTS is guarded: incompatible pre-existing schemas fail explicitly.
DO $$ DECLARE field record; BEGIN
 FOR field IN SELECT * FROM (VALUES
 ('tada_policy','office_order_no','character varying'),
 ('tada_policy','applicable_to','character varying'),
 ('tada_policy','version','bigint'),
 ('tada_journey_entitlement','travel_class_code','character varying'),
 ('tada_journey_entitlement','travel_class_label','character varying'),
 ('tada_journey_entitlement','active','boolean'),
 ('tada_journey_entitlement','applicable_for_ltc','boolean')) AS required(table_name,column_name,data_type)
 LOOP
  IF NOT EXISTS(SELECT 1 FROM information_schema.columns c WHERE c.table_schema=current_schema() AND c.table_name=field.table_name AND c.column_name=field.column_name AND c.data_type=field.data_type) THEN
   RAISE EXCEPTION 'V175 incompatible TA/DA schema: %.% expected %',field.table_name,field.column_name,field.data_type;
  END IF;
 END LOOP;
END $$;
ALTER TABLE ltc_applications ADD COLUMN journey_mode VARCHAR(20), ADD COLUMN travel_category VARCHAR(30), ADD COLUMN journey_business_date DATE;
ALTER TABLE ltc_sanction_ledger ADD COLUMN tada_journey_snapshot JSONB;
