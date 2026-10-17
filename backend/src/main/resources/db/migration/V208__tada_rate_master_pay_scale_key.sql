-- TA/DA lodging and daily-allowance ceilings are determined by pay scale, city
-- class and effective date. Keep designation_id as historical source data only.
ALTER TABLE tada_rate_master
    ADD COLUMN grade_scale_id BIGINT REFERENCES grade_scale_master(id),
    ADD COLUMN rate_key_migration_state VARCHAR(30) NOT NULL DEFAULT 'LEGACY_UNRESOLVED';
ALTER TABLE tada_rate_master ALTER COLUMN designation_id DROP NOT NULL;
ALTER TABLE tada_rate_master ADD CONSTRAINT ck_tada_rate_master_key_state
    CHECK (rate_key_migration_state IN ('LEGACY_UNRESOLVED', 'MIGRATED_FROM_DESIGNATION', 'PAY_SCALE_NATIVE'));

-- Map only unambiguous legacy records. Conflicts remain visible for authorised correction.
WITH eligible AS (
    SELECT r.id, d.grade_scale_id
    FROM tada_rate_master r JOIN designations d ON d.id = r.designation_id
    JOIN (
        SELECT d2.grade_scale_id, r2.city_class
        FROM tada_rate_master r2 JOIN designations d2 ON d2.id = r2.designation_id
        WHERE r2.status = 'PUBLISHED' AND r2.deleted_at IS NULL AND d2.grade_scale_id IS NOT NULL
        GROUP BY d2.grade_scale_id, r2.city_class HAVING COUNT(*) = 1
    ) u ON u.grade_scale_id = d.grade_scale_id AND u.city_class = r.city_class
    WHERE r.status = 'PUBLISHED' AND r.deleted_at IS NULL AND d.grade_scale_id IS NOT NULL
)
UPDATE tada_rate_master r SET grade_scale_id = eligible.grade_scale_id,
    rate_key_migration_state = 'MIGRATED_FROM_DESIGNATION'
FROM eligible WHERE r.id = eligible.id;

CREATE UNIQUE INDEX uq_tada_rate_master_scale_city_effective_published
    ON tada_rate_master (grade_scale_id, city_class, effective_from)
    WHERE grade_scale_id IS NOT NULL AND status = 'PUBLISHED' AND deleted_at IS NULL;
CREATE INDEX ix_tada_rate_master_scale_city_effective
    ON tada_rate_master (grade_scale_id, city_class, effective_from DESC) WHERE deleted_at IS NULL;
