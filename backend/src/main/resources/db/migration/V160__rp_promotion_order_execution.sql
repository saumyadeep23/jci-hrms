-- Release 09: orchestration around an approved Release 08 panel entry.
-- Execution remains exclusively in POST-07 post_movement_requests/events.
CREATE EXTENSION IF NOT EXISTS pgcrypto;

-- V145 introduced APPROVED_PENDING. Release 09 adds a distinct, auditable
-- reservation state without creating an incumbent before its IST effective date.
-- RESERVED_FOR_PROMOTION is 22 characters; widen the pre-Release-09 column
-- before applying the expanded constraint. PostgreSQL requires dependent
-- views to be recreated when a referenced column type changes.
DROP VIEW IF EXISTS v_post_group_capacity_diagnostics;
DROP VIEW IF EXISTS v_post_establishment_summary;
DROP VIEW IF EXISTS v_post_roster_current;
DROP VIEW IF EXISTS vw_post_vacancy_register;
DROP VIEW IF EXISTS vw_post_current_register;
ALTER TABLE post_master ALTER COLUMN vacancy_status TYPE VARCHAR(30);
ALTER TABLE post_master DROP CONSTRAINT IF EXISTS chk_post_master_vacancy_status;
ALTER TABLE post_master ADD CONSTRAINT chk_post_master_vacancy_status
  CHECK (vacancy_status IN ('VACANT','OCCUPIED','FROZEN','ABOLISHED','APPROVED_PENDING','RESERVED_FOR_PROMOTION'));

CREATE VIEW v_post_roster_current AS
SELECT
    pm.id AS post_id, pm.post_code, pm.post_number, pm.business_post_code,
    pm.legacy_post_code, pm.title AS post_title, d.name AS department_name,
    desig.title AS designation_name, pm.vacancy_status, rm.id AS mapping_id,
    rm.roster_category, rm.roster_point_reference, rm.liaison_officer_reference,
    rm.liaison_officer_employee_id, rm.verified_on, rm.effective_from,
    rm.source_order_reference, rm.source_order_date, rm.approved_by, rm.approved_at
FROM post_master pm
JOIN departments d ON d.id = pm.department_id
JOIN designations desig ON desig.id = pm.designation_id
JOIN post_roster_mappings rm ON rm.post_id = pm.id
WHERE pm.deleted_at IS NULL AND rm.effective_to IS NULL AND rm.deleted_at IS NULL;

CREATE VIEW v_post_establishment_summary AS
SELECT
    rm.roster_category,
    COUNT(pm.id) AS sanctioned,
    COUNT(pm.id) FILTER (WHERE pm.vacancy_status = 'OCCUPIED') AS occupied,
    COUNT(pm.id) FILTER (WHERE pm.vacancy_status = 'VACANT') AS assignable_vacant,
    COUNT(pm.id) FILTER (WHERE pm.vacancy_status = 'FROZEN') AS frozen,
    COUNT(pm.id) FILTER (WHERE pm.vacancy_status = 'ABOLISHED') AS abolished
FROM post_master pm
JOIN post_roster_mappings rm ON rm.post_id = pm.id
WHERE pm.deleted_at IS NULL AND rm.effective_to IS NULL AND rm.deleted_at IS NULL
GROUP BY rm.roster_category;

CREATE VIEW v_post_group_capacity_diagnostics AS
SELECT
    g.id AS group_id, g.group_code, g.title, g.cadre,
    g.sanctioned_number AS sanctioned_count,
    COUNT(pm.id) FILTER (WHERE pm.deleted_at IS NULL) AS seats_active,
    COUNT(pm.id) FILTER (WHERE pm.deleted_at IS NULL AND pm.vacancy_status = 'OCCUPIED') AS seats_occupied,
    COUNT(pm.id) FILTER (WHERE pm.deleted_at IS NULL AND pm.vacancy_status = 'VACANT') AS seats_vacant,
    GREATEST(0, g.sanctioned_number - COUNT(pm.id) FILTER (WHERE pm.deleted_at IS NULL)) AS capacity_remaining,
    CASE WHEN COUNT(pm.id) FILTER (WHERE pm.deleted_at IS NULL) > g.sanctioned_number THEN TRUE ELSE FALSE END AS capacity_breach
FROM sanctioned_scale_groups g
LEFT JOIN (
    SELECT DISTINCT ON (a.post_id) a.post_id, a.group_id
    FROM post_scale_group_assignments a
    WHERE a.effective_date <= CURRENT_DATE
      AND (a.effective_end_date IS NULL OR a.effective_end_date >= CURRENT_DATE)
    ORDER BY a.post_id, a.effective_date DESC
) cur ON cur.group_id = g.id
LEFT JOIN post_master pm ON pm.id = cur.post_id
GROUP BY g.id, g.group_code, g.title, g.cadre, g.sanctioned_number;

-- These legacy operational views only exist in the older operational schema.
-- Recreate them when present by shape; a clean Flyway schema has no post_status
-- column and must not receive an invented legacy view.
DO $post_views$
BEGIN
IF EXISTS (
    SELECT 1 FROM information_schema.columns
    WHERE table_schema = 'public' AND table_name = 'post_master' AND column_name = 'post_status'
) THEN
EXECUTE $view$
CREATE VIEW vw_post_current_register AS
SELECT pm.id AS post_id, pm.post_number, pm.business_post_code, pm.legacy_post_code,
       pm.title AS post_title, pm.post_status, pm.vacancy_status, pm.is_budgeted,
       pm.effective_start_date, pm.effective_end_date, pm.sanction_order_reference,
       pm.sanction_order_date, pm.department_id, d.code AS department_code,
       d.name AS department_name, pm.designation_id, des.code AS designation_code,
       des.title AS designation_title, pm.ro_id, ro.ro_code, ro.ro_name, pm.dpc_id,
       dpc.dpc_code, dpc.dpc_name, inc.id AS substantive_incumbency_id,
       inc.employee_id AS substantive_employee_id, e.employee_code AS substantive_employee_code,
       e.full_name AS substantive_employee_name, inc.start_date AS incumbency_start_date,
       inc.order_reference AS incumbency_order_reference
FROM post_master pm
JOIN departments d ON d.id = pm.department_id
JOIN designations des ON des.id = pm.designation_id
LEFT JOIN ro_master ro ON ro.id = pm.ro_id
LEFT JOIN dpc_master dpc ON dpc.id = pm.dpc_id
LEFT JOIN post_incumbency inc ON inc.post_id = pm.id
  AND inc.assignment_type::text = 'SUBSTANTIVE' AND inc.is_active = TRUE AND inc.deleted_at IS NULL
LEFT JOIN employees e ON e.id = inc.employee_id
WHERE pm.deleted_at IS NULL
$view$;

EXECUTE $view$
CREATE VIEW vw_post_vacancy_register AS
SELECT r.*,
       CASE WHEN r.post_status::text IN ('FROZEN', 'ABOLISHED', 'APPROVED_PENDING') THEN FALSE
            WHEN r.substantive_employee_id IS NOT NULL THEN FALSE
            ELSE TRUE END AS is_assignable_vacancy
FROM vw_post_current_register r
$view$;
END IF;
END
$post_views$;

CREATE TABLE IF NOT EXISTS rp_promotion_orders (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    order_number VARCHAR(100) NOT NULL UNIQUE,
    panel_entry_id BIGINT NOT NULL REFERENCES rp_case_panel_entries(id),
    target_post_id BIGINT REFERENCES post_master(id),
    effective_date DATE NOT NULL,
    order_status VARCHAR(40) NOT NULL DEFAULT 'DRAFT',
    idempotency_key VARCHAR(100) NOT NULL UNIQUE,
    movement_request_id BIGINT REFERENCES post_movement_requests(id),
    created_by VARCHAR(100) NOT NULL,
    submitted_by VARCHAR(100), submitted_at TIMESTAMPTZ,
    approved_by VARCHAR(100), approved_at TIMESTAMPTZ,
    executed_by VARCHAR(100), executed_at TIMESTAMPTZ,
    execution_attempt_count INTEGER NOT NULL DEFAULT 0,
    last_execution_attempt_at TIMESTAMPTZ,
    execution_error_detail TEXT,
    execution_failure_state VARCHAR(20),
    processed_at TIMESTAMPTZ,
    cancelled_by VARCHAR(100), cancelled_at TIMESTAMPTZ, cancellation_reason TEXT,
    reason_code VARCHAR(80), remarks TEXT,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(), updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    reserve_draw_reason VARCHAR(80), reserve_authority_reference VARCHAR(200), reserve_drawn_at TIMESTAMPTZ, reserve_drawn_by VARCHAR(100),
    reserve_draw BOOLEAN NOT NULL DEFAULT FALSE,
    CONSTRAINT ck_rp_promotion_order_status CHECK (order_status IN ('DRAFT','SUBMITTED','APPROVED','APPROVED_PENDING_MOVEMENT','EXECUTED','WITHDRAWN','CANCELLED','BLOCKED','EXPIRED'))
);
CREATE INDEX IF NOT EXISTS ix_rp_promotion_orders_status ON rp_promotion_orders(order_status);
CREATE INDEX IF NOT EXISTS ix_rp_promotion_orders_entry ON rp_promotion_orders(panel_entry_id);
CREATE UNIQUE INDEX IF NOT EXISTS uq_rp_promotion_orders_consumed_reserve_entry
  ON rp_promotion_orders(panel_entry_id) WHERE reserve_draw = TRUE;

CREATE TABLE IF NOT EXISTS rp_promotion_target_reservation (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(), order_id UUID NOT NULL REFERENCES rp_promotion_orders(id),
    target_post_id BIGINT NOT NULL REFERENCES post_master(id), reservation_status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    effective_date DATE NOT NULL, idempotency_key VARCHAR(120) NOT NULL UNIQUE, correlation_id VARCHAR(120),
    detail_json JSONB NOT NULL DEFAULT '{}'::jsonb, created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_by VARCHAR(100) NOT NULL, created_role VARCHAR(80) NOT NULL, consumed_at TIMESTAMPTZ, consumed_by VARCHAR(100), consumed_role VARCHAR(80),
    released_at TIMESTAMPTZ, released_by VARCHAR(100), released_role VARCHAR(80), version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT ck_rp_promotion_target_reservation_status CHECK (reservation_status IN ('ACTIVE','CONSUMED','RELEASED','EXPIRED','CANCELLED'))
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_rp_promotion_active_target_reservation ON rp_promotion_target_reservation(target_post_id) WHERE reservation_status = 'ACTIVE';
CREATE UNIQUE INDEX IF NOT EXISTS uq_rp_promotion_active_order_reservation ON rp_promotion_target_reservation(order_id) WHERE reservation_status = 'ACTIVE';
CREATE INDEX IF NOT EXISTS ix_rp_promotion_target_reservation_order ON rp_promotion_target_reservation(order_id);

CREATE TABLE IF NOT EXISTS rp_promotion_order_audit (
    id BIGSERIAL PRIMARY KEY, order_id UUID NOT NULL REFERENCES rp_promotion_orders(id),
    action_code VARCHAR(40) NOT NULL, actor VARCHAR(100) NOT NULL,
    reason_code VARCHAR(80), details_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS ix_rp_promotion_order_audit_order ON rp_promotion_order_audit(order_id, id);
ALTER TABLE rp_promotion_order_audit ADD COLUMN IF NOT EXISTS actor_role VARCHAR(80);
ALTER TABLE rp_promotion_order_audit ADD COLUMN IF NOT EXISTS idempotency_key VARCHAR(120);
ALTER TABLE rp_promotion_order_audit ADD COLUMN IF NOT EXISTS case_id UUID;
ALTER TABLE rp_promotion_order_audit ADD COLUMN IF NOT EXISTS correlation_id VARCHAR(120);

CREATE TABLE IF NOT EXISTS rp_promotion_order_exceptions (
    id BIGSERIAL PRIMARY KEY, order_id UUID NOT NULL REFERENCES rp_promotion_orders(id),
    reason_code VARCHAR(80) NOT NULL, snapshot_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    resolved_at TIMESTAMPTZ, resolved_by VARCHAR(100), created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- Signal only: Release 09 never changes the authoritative seniority register.
CREATE TABLE IF NOT EXISTS rp_promotion_seniority_signals (
    id BIGSERIAL PRIMARY KEY, order_id UUID NOT NULL UNIQUE REFERENCES rp_promotion_orders(id),
    employee_id BIGINT NOT NULL REFERENCES employees(id), movement_request_id BIGINT NOT NULL REFERENCES post_movement_requests(id),
    case_id UUID NOT NULL REFERENCES rp_case(id), source_post_id BIGINT REFERENCES post_master(id), target_post_id BIGINT REFERENCES post_master(id),
    seniority_version_id UUID NOT NULL, merit_rank INTEGER NOT NULL, idempotency_key VARCHAR(100) NOT NULL UNIQUE,
    event_type VARCHAR(50) NOT NULL DEFAULT 'PROMOTION_EFFECTIVE', effective_date DATE NOT NULL, signal_status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    payload_json JSONB NOT NULL DEFAULT '{}'::jsonb, emitted_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    processed_at TIMESTAMPTZ, created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

INSERT INTO permissions(code, description) VALUES
 ('POST_RP_ORDER_VIEW','View R&P promotion orders and execution audit.'),
 ('POST_RP_ORDER_CREATE','Create, submit, withdraw R&P promotion orders.'),
 ('POST_RP_ORDER_APPROVE','Approve or cancel R&P promotion orders.'),
 ('POST_RP_ORDER_EXECUTE','Execute approved R&P promotion orders through POST-07.')
ON CONFLICT (code) DO NOTHING;
INSERT INTO role_permissions(role_code, permission_code) VALUES
 ('HR_MAKER_PERS','POST_RP_ORDER_VIEW'),('HR_MAKER_PERS','POST_RP_ORDER_CREATE'),
 ('HR_ADMIN_PERS','POST_RP_ORDER_VIEW'),
 ('HR_ADMIN','POST_RP_ORDER_VIEW'),('HR_ADMIN','POST_RP_ORDER_APPROVE'),
 ('HR_ADMIN_PERS','POST_RP_ORDER_EXECUTE'),
 ('AUDITOR','POST_RP_ORDER_VIEW') ON CONFLICT DO NOTHING;
