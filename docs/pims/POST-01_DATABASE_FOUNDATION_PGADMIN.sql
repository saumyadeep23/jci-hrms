/*
POST-01 — Post Management Database Foundation
Target: PostgreSQL / pgAdmin

Purpose
  Add the P7 foundation around the existing public.post_master and
  public.post_incumbency tables. This is additive: it does not delete,
  rename or alter the meaning of existing post_code or incumbent records.

Run order
  1. Run Section A (pre-flight) and resolve every returned duplicate.
  2. Take a database backup.
  3. Run Sections B–H as ONE transaction in a maintenance window.

Important
  * Existing post_master.post_code remains supported as the legacy/current
    application code until POST-02 changes application behaviour.
  * business_post_code is seeded from post_code for existing rows; its strict
    Unit-Department-Grade-Sequence format is enforced at POST-02, after HR
    has approved the source master codes.
  * post_number is an immutable 10-digit operational identifier. Existing
    seats receive numbers during this migration; future final-approval logic
    must use the sequence, not hand-enter a number.
  * Do not run a Flyway migration with the same changes afterwards. If this
    script is promoted into Flyway, allocate the next unused V-number then.
*/

/* ========================================================================
   A. PRE-FLIGHT — READ ONLY. Do not continue if either query returns rows.
   ======================================================================== */

-- Duplicate post codes, including archived rows, would violate the permanent
-- “never reuse” business-code rule once the initial history is seeded.
SELECT post_code, COUNT(*) AS row_count, array_agg(id ORDER BY id) AS post_ids
FROM public.post_master
GROUP BY post_code
HAVING COUNT(*) > 1;

-- A post must not have more than one active substantive incumbent.
SELECT post_id, COUNT(*) AS active_substantive_count,
       array_agg(id ORDER BY id) AS incumbency_ids
FROM public.post_incumbency
WHERE deleted_at IS NULL
  AND is_active = TRUE
  AND assignment_type = 'SUBSTANTIVE'
GROUP BY post_id
HAVING COUNT(*) > 1;

/* ========================================================================
   B. FOUNDATION DDL
   ======================================================================== */
BEGIN;

-- The sequence is deliberately independent from post_master.id. post_master.id
-- stays the technical surrogate primary key already used by integrations.
CREATE SEQUENCE IF NOT EXISTS public.post_number_sequence
    AS BIGINT
    START WITH 1000000000
    INCREMENT BY 1
    MINVALUE 1000000000
    MAXVALUE 9999999999
    NO CYCLE;

ALTER TABLE public.post_master
    ADD COLUMN IF NOT EXISTS post_number VARCHAR(10),
    ADD COLUMN IF NOT EXISTS business_post_code VARCHAR(50),
    ADD COLUMN IF NOT EXISTS legacy_post_code VARCHAR(100),
    ADD COLUMN IF NOT EXISTS post_status VARCHAR(30),
    ADD COLUMN IF NOT EXISTS effective_start_date DATE,
    ADD COLUMN IF NOT EXISTS effective_end_date DATE,
    ADD COLUMN IF NOT EXISTS sanction_order_reference VARCHAR(100),
    ADD COLUMN IF NOT EXISTS sanction_order_date DATE,
    ADD COLUMN IF NOT EXISTS created_by_user_id BIGINT REFERENCES public.application_users(id),
    ADD COLUMN IF NOT EXISTS approved_by_user_id BIGINT REFERENCES public.application_users(id),
    ADD COLUMN IF NOT EXISTS approved_at TIMESTAMPTZ;

-- Allocate a permanent 10-digit number to each existing sanctioned seat only
-- where it does not already have one. The exact business mapping is reported
-- by the migration evidence query in Section H.
UPDATE public.post_master
SET post_number = LPAD(nextval('public.post_number_sequence')::TEXT, 10, '0')
WHERE post_number IS NULL;

-- Preserve the existing code as both the initial display code and the legacy
-- lookup value. A later approved change may update business_post_code, while
-- legacy_post_code remains a searchable cross-reference.
UPDATE public.post_master
SET business_post_code = post_code
WHERE business_post_code IS NULL;

UPDATE public.post_master
SET legacy_post_code = post_code
WHERE legacy_post_code IS NULL;

-- Current operational status is initialised from the already implemented
-- vacancy_status. Future lifecycle workflow is delivered in POST-04.
UPDATE public.post_master
SET post_status = CASE
    WHEN COALESCE(is_active, TRUE) = FALSE THEN 'ABOLISHED'
    WHEN vacancy_status = 'OCCUPIED' THEN 'OCCUPIED'
    ELSE 'VACANT'
END
WHERE post_status IS NULL;

UPDATE public.post_master
SET effective_start_date = COALESCE(effective_start_date, created_at::DATE, CURRENT_DATE)
WHERE effective_start_date IS NULL;

ALTER TABLE public.post_master
    ALTER COLUMN post_number SET NOT NULL,
    ALTER COLUMN business_post_code SET NOT NULL,
    ALTER COLUMN post_status SET NOT NULL,
    ALTER COLUMN effective_start_date SET NOT NULL;

-- New application writes must obtain an identifier from this sequence. POST-02
-- will call this only at final approval, not at a draft/request stage.
ALTER TABLE public.post_master
    ALTER COLUMN post_number
    SET DEFAULT LPAD(nextval('public.post_number_sequence')::TEXT, 10, '0');

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'ck_post_master_post_number') THEN
        ALTER TABLE public.post_master
            ADD CONSTRAINT ck_post_master_post_number
            CHECK (post_number ~ '^[0-9]{10}$');
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'ck_post_master_status') THEN
        ALTER TABLE public.post_master
            ADD CONSTRAINT ck_post_master_status
            CHECK (post_status IN ('APPROVED_PENDING', 'VACANT', 'OCCUPIED', 'FROZEN', 'ABOLISHED'));
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'ck_post_master_effective_dates') THEN
        ALTER TABLE public.post_master
            ADD CONSTRAINT ck_post_master_effective_dates
            CHECK (effective_end_date IS NULL OR effective_end_date >= effective_start_date);
    END IF;
END $$;

-- post_number and business_post_code are enterprise-wide unique even after
-- abolition or soft deletion. This is the DB backstop for “never reuse”.
CREATE UNIQUE INDEX IF NOT EXISTS uq_post_master_post_number
    ON public.post_master (post_number);
CREATE UNIQUE INDEX IF NOT EXISTS uq_post_master_business_post_code
    ON public.post_master (business_post_code);
CREATE INDEX IF NOT EXISTS ix_post_master_legacy_post_code
    ON public.post_master (legacy_post_code);
CREATE INDEX IF NOT EXISTS ix_post_master_status_effective
    ON public.post_master (post_status, effective_start_date, effective_end_date)
    WHERE deleted_at IS NULL;

/* ========================================================================
   C. EFFECTIVE-DATED POST VERSION HISTORY
   No row is overwritten as the authoritative historical version.
   ======================================================================== */
CREATE TABLE IF NOT EXISTS public.post_master_version (
    id                              BIGSERIAL PRIMARY KEY,
    post_id                         BIGINT NOT NULL REFERENCES public.post_master(id),
    version_no                      INTEGER NOT NULL,
    effective_from                  DATE NOT NULL,
    effective_to                    DATE,
    business_post_code              VARCHAR(50) NOT NULL,
    title                           VARCHAR(150) NOT NULL,
    department_id                   BIGINT NOT NULL REFERENCES public.departments(id),
    designation_id                  BIGINT NOT NULL REFERENCES public.designations(id),
    ro_id                           BIGINT REFERENCES public.ro_master(id),
    dpc_id                          BIGINT REFERENCES public.dpc_master(id),
    operational_reporting_post_id   BIGINT REFERENCES public.post_master(id),
    administrative_reporting_post_id BIGINT REFERENCES public.post_master(id),
    accepting_authority_post_id     BIGINT REFERENCES public.post_master(id),
    post_status                     VARCHAR(30) NOT NULL,
    is_budgeted                     BOOLEAN NOT NULL DEFAULT TRUE,
    sanction_order_reference        VARCHAR(100),
    sanction_order_date             DATE,
    change_reason                   VARCHAR(500) NOT NULL,
    source_reference                VARCHAR(100),
    approved_by_user_id             BIGINT REFERENCES public.application_users(id),
    approved_at                     TIMESTAMPTZ,
    created_at                      TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_post_master_version_no UNIQUE (post_id, version_no),
    CONSTRAINT ck_post_master_version_dates
        CHECK (effective_to IS NULL OR effective_to >= effective_from),
    CONSTRAINT ck_post_master_version_status
        CHECK (post_status IN ('APPROVED_PENDING', 'VACANT', 'OCCUPIED', 'FROZEN', 'ABOLISHED'))
);

CREATE INDEX IF NOT EXISTS ix_post_master_version_as_of
    ON public.post_master_version (post_id, effective_from DESC);

-- Seed one immutable baseline version for every existing post where a
-- baseline has not already been seeded by a previous controlled execution.
INSERT INTO public.post_master_version (
    post_id, version_no, effective_from, effective_to, business_post_code,
    title, department_id, designation_id, ro_id, dpc_id,
    operational_reporting_post_id, administrative_reporting_post_id,
    accepting_authority_post_id, post_status, is_budgeted,
    sanction_order_reference, sanction_order_date, change_reason, source_reference,
    approved_by_user_id, approved_at
)
SELECT pm.id, 1, pm.effective_start_date, pm.effective_end_date,
       pm.business_post_code, pm.title, pm.department_id, pm.designation_id,
       pm.ro_id, pm.dpc_id, pm.operational_reporting_post_id,
       pm.administrative_reporting_post_id, pm.accepting_authority_post_id,
       pm.post_status, COALESCE(pm.is_budgeted, TRUE),
       pm.sanction_order_reference, pm.sanction_order_date,
       'POST-01 baseline migration', 'POST-01',
       pm.approved_by_user_id, pm.approved_at
FROM public.post_master pm
WHERE NOT EXISTS (
    SELECT 1 FROM public.post_master_version v WHERE v.post_id = pm.id
);

/* ========================================================================
   D. CODE HISTORY / LEGACY CROSS-REFERENCE
   BUSINESS codes are globally unique. LEGACY codes may be duplicated in old
   registers and are therefore indexed rather than forced unique.
   ======================================================================== */
CREATE TABLE IF NOT EXISTS public.post_code_history (
    id                    BIGSERIAL PRIMARY KEY,
    post_id               BIGINT NOT NULL REFERENCES public.post_master(id),
    code_type             VARCHAR(20) NOT NULL,
    code_value            VARCHAR(100) NOT NULL,
    valid_from            DATE NOT NULL,
    valid_to              DATE,
    source_system         VARCHAR(50) NOT NULL DEFAULT 'HRMS',
    source_reference      VARCHAR(150),
    is_current            BOOLEAN NOT NULL DEFAULT FALSE,
    created_at            TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_by_user_id    BIGINT REFERENCES public.application_users(id),
    CONSTRAINT ck_post_code_history_type
        CHECK (code_type IN ('BUSINESS', 'LEGACY')),
    CONSTRAINT ck_post_code_history_dates
        CHECK (valid_to IS NULL OR valid_to >= valid_from)
);

-- A display/business code is reserved forever, including after it ceases to
-- be current. This is intentionally not filtered by valid_to or is_current.
CREATE UNIQUE INDEX IF NOT EXISTS uq_post_code_history_business_never_reuse
    ON public.post_code_history (code_value)
    WHERE code_type = 'BUSINESS';
CREATE INDEX IF NOT EXISTS ix_post_code_history_legacy_lookup
    ON public.post_code_history (code_value)
    WHERE code_type = 'LEGACY';
CREATE INDEX IF NOT EXISTS ix_post_code_history_post_current
    ON public.post_code_history (post_id, is_current);

INSERT INTO public.post_code_history (
    post_id, code_type, code_value, valid_from, source_system,
    source_reference, is_current
)
SELECT pm.id, 'BUSINESS', pm.business_post_code, pm.effective_start_date,
       'HRMS', 'POST-01 baseline migration', TRUE
FROM public.post_master pm
WHERE NOT EXISTS (
    SELECT 1 FROM public.post_code_history h
    WHERE h.post_id = pm.id
      AND h.code_type = 'BUSINESS'
      AND h.code_value = pm.business_post_code
);

INSERT INTO public.post_code_history (
    post_id, code_type, code_value, valid_from, source_system,
    source_reference, is_current
)
SELECT pm.id, 'LEGACY', pm.legacy_post_code, pm.effective_start_date,
       'LEGACY_REGISTER', 'POST-01 baseline migration', TRUE
FROM public.post_master pm
WHERE pm.legacy_post_code IS NOT NULL
  AND NOT EXISTS (
      SELECT 1 FROM public.post_code_history h
      WHERE h.post_id = pm.id
        AND h.code_type = 'LEGACY'
        AND h.code_value = pm.legacy_post_code
  );

/* ========================================================================
   E. APPEND-ONLY AUDIT EVENT LEDGER
   The application will set app.user_id and app.request_id in a transaction
   from POST-03/04 onward. Until then the database principal is retained.
   ======================================================================== */
CREATE TABLE IF NOT EXISTS public.post_audit_event (
    id                    BIGSERIAL PRIMARY KEY,
    event_at              TIMESTAMPTZ NOT NULL DEFAULT now(),
    event_type            VARCHAR(40) NOT NULL,
    post_id               BIGINT NOT NULL REFERENCES public.post_master(id),
    post_number           VARCHAR(10) NOT NULL,
    request_id            VARCHAR(80),
    actor_user_id         BIGINT REFERENCES public.application_users(id),
    actor_db_user         VARCHAR(128) NOT NULL DEFAULT current_user,
    before_data           JSONB,
    after_data            JSONB,
    source_reference      VARCHAR(150),
    CONSTRAINT ck_post_audit_event_type
        CHECK (event_type IN ('CREATE', 'UPDATE', 'STATUS_CHANGE', 'ABOLISH', 'RESTORE', 'MIGRATION'))
);

CREATE INDEX IF NOT EXISTS ix_post_audit_event_post_time
    ON public.post_audit_event (post_id, event_at DESC);
CREATE INDEX IF NOT EXISTS ix_post_audit_event_request
    ON public.post_audit_event (request_id)
    WHERE request_id IS NOT NULL;

CREATE OR REPLACE FUNCTION public.fn_post_master_audit()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    v_actor_user_id BIGINT;
    v_request_id VARCHAR(80);
    v_event_type VARCHAR(40);
BEGIN
    BEGIN
        v_actor_user_id := NULLIF(current_setting('app.user_id', TRUE), '')::BIGINT;
    EXCEPTION WHEN invalid_text_representation THEN
        v_actor_user_id := NULL;
    END;
    v_request_id := NULLIF(current_setting('app.request_id', TRUE), '');
    v_event_type := CASE
        WHEN TG_OP = 'INSERT' THEN 'CREATE'
        WHEN OLD.post_status IS DISTINCT FROM NEW.post_status THEN 'STATUS_CHANGE'
        ELSE 'UPDATE'
    END;

    INSERT INTO public.post_audit_event (
        event_type, post_id, post_number, request_id, actor_user_id,
        before_data, after_data, source_reference
    ) VALUES (
        v_event_type, NEW.id, NEW.post_number, v_request_id, v_actor_user_id,
        CASE WHEN TG_OP = 'INSERT' THEN NULL ELSE to_jsonb(OLD) END,
        to_jsonb(NEW), COALESCE(NEW.sanction_order_reference, 'POST_MASTER')
    );
    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_post_master_audit ON public.post_master;
CREATE TRIGGER trg_post_master_audit
AFTER INSERT OR UPDATE ON public.post_master
FOR EACH ROW EXECUTE FUNCTION public.fn_post_master_audit();

-- Initial baseline audit evidence (the trigger is intentionally created after
-- seeding to avoid generating one event per preliminary DDL backfill update).
INSERT INTO public.post_audit_event (
    event_type, post_id, post_number, after_data, source_reference
)
SELECT 'MIGRATION', pm.id, pm.post_number, to_jsonb(pm), 'POST-01 baseline migration'
FROM public.post_master pm
WHERE NOT EXISTS (
    SELECT 1 FROM public.post_audit_event a
    WHERE a.post_id = pm.id AND a.event_type = 'MIGRATION'
      AND a.source_reference = 'POST-01 baseline migration'
);

/* ========================================================================
   F. READ VIEWS
   These views do not replace current application queries. They provide the
   stable Post-01 register read-model for reports and later P7 screens.
   ======================================================================== */
CREATE OR REPLACE VIEW public.vw_post_current_register AS
SELECT
    pm.id AS post_id,
    pm.post_number,
    pm.business_post_code,
    pm.legacy_post_code,
    pm.title AS post_title,
    pm.post_status,
    pm.vacancy_status,
    pm.is_budgeted,
    pm.effective_start_date,
    pm.effective_end_date,
    pm.sanction_order_reference,
    pm.sanction_order_date,
    pm.department_id,
    d.code AS department_code,
    d.name AS department_name,
    pm.designation_id,
    des.code AS designation_code,
    des.title AS designation_title,
    pm.ro_id,
    ro.ro_code,
    ro.ro_name,
    pm.dpc_id,
    dpc.dpc_code,
    dpc.dpc_name,
    inc.id AS substantive_incumbency_id,
    inc.employee_id AS substantive_employee_id,
    e.employee_code AS substantive_employee_code,
    e.full_name AS substantive_employee_name,
    inc.start_date AS incumbency_start_date,
    inc.order_reference AS incumbency_order_reference
FROM public.post_master pm
JOIN public.departments d ON d.id = pm.department_id
JOIN public.designations des ON des.id = pm.designation_id
LEFT JOIN public.ro_master ro ON ro.id = pm.ro_id
LEFT JOIN public.dpc_master dpc ON dpc.id = pm.dpc_id
LEFT JOIN public.post_incumbency inc
       ON inc.post_id = pm.id
      AND inc.assignment_type = 'SUBSTANTIVE'
      AND inc.is_active = TRUE
      AND inc.deleted_at IS NULL
LEFT JOIN public.employees e ON e.id = inc.employee_id
WHERE pm.deleted_at IS NULL;

CREATE OR REPLACE VIEW public.vw_post_vacancy_register AS
SELECT
    r.*,
    CASE
        WHEN r.post_status IN ('FROZEN', 'ABOLISHED', 'APPROVED_PENDING') THEN FALSE
        WHEN r.substantive_employee_id IS NOT NULL THEN FALSE
        ELSE TRUE
    END AS is_assignable_vacancy
FROM public.vw_post_current_register r;

COMMIT;

/* ========================================================================
   G. POST-RUN VALIDATION — READ ONLY
   ======================================================================== */

-- Must all return zero rows.
SELECT id, post_number, business_post_code
FROM public.post_master
WHERE post_number !~ '^[0-9]{10}$'
   OR business_post_code IS NULL
   OR post_status IS NULL
   OR effective_start_date IS NULL;

SELECT post_id, COUNT(*) AS current_business_codes
FROM public.post_code_history
WHERE code_type = 'BUSINESS' AND is_current = TRUE
GROUP BY post_id
HAVING COUNT(*) <> 1;

-- Re-run the substantive-incumbency duplicate pre-flight query.
SELECT post_id, COUNT(*) AS active_substantive_count
FROM public.post_incumbency
WHERE deleted_at IS NULL
  AND is_active = TRUE
  AND assignment_type = 'SUBSTANTIVE'
GROUP BY post_id
HAVING COUNT(*) > 1;

/* ========================================================================
   H. MIGRATION EVIDENCE EXPORT
   Save the result in the P7 change record before proceeding to POST-02.
   ======================================================================== */
SELECT post_id, post_number, business_post_code, legacy_post_code,
       post_status, vacancy_status, is_budgeted, department_code,
       designation_code, substantive_employee_code, substantive_employee_name
FROM public.vw_post_current_register
ORDER BY post_number;
