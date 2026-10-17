-- Keeps the governed POST-02 approval write model compatible with retained
-- POST-01 registers.  Existing databases may require these legacy columns;
-- clean databases receive them so the JPA mappings validate consistently.

ALTER TABLE post_master
    ADD COLUMN IF NOT EXISTS post_status VARCHAR(30),
    ADD COLUMN IF NOT EXISTS effective_start_date DATE;

ALTER TABLE post_code_history
    ADD COLUMN IF NOT EXISTS valid_from DATE;

UPDATE post_code_history
SET valid_from = effective_from
WHERE valid_from IS NULL;

ALTER TABLE post_master_version
    ADD COLUMN IF NOT EXISTS version_no INT,
    ADD COLUMN IF NOT EXISTS business_post_code VARCHAR(50),
    ADD COLUMN IF NOT EXISTS title VARCHAR(150),
    ADD COLUMN IF NOT EXISTS department_id BIGINT,
    ADD COLUMN IF NOT EXISTS designation_id BIGINT,
    ADD COLUMN IF NOT EXISTS post_status VARCHAR(30),
    ADD COLUMN IF NOT EXISTS is_budgeted BOOLEAN,
    ADD COLUMN IF NOT EXISTS change_reason TEXT;

UPDATE post_master_version v
SET version_no = COALESCE(v.version_no, v.version_number),
    business_post_code = COALESCE(v.business_post_code, p.business_post_code),
    title = COALESCE(v.title, p.title),
    department_id = COALESCE(v.department_id, p.department_id),
    designation_id = COALESCE(v.designation_id, p.designation_id),
    post_status = COALESCE(v.post_status, p.vacancy_status),
    is_budgeted = COALESCE(v.is_budgeted, p.is_budgeted),
    change_reason = COALESCE(v.change_reason, 'POST-01-MIGRATION')
FROM post_master p
WHERE p.id = v.post_id;
