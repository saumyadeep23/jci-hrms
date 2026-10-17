-- V172: LTC-3 + LTC-5 — Employee LTC Portal & HR Scrutiny Workbench
--
-- Introduces the application lifecycle and immutable workflow history tables.
-- LTC-3: employee submits, resubmits and tracks their own applications.
-- LTC-5: HR scrutiny workbench — take up, return, recommend, sanction, reject.
--
-- Consumes LTC-2/6 entitlement via sanctionAndConsume() at sanction time.
-- NOT applied to operational jcihrms.
-- Flyway head after this migration: V172.
-- ============================================================================

-- ---- Permissions ---------------------------------------------------------

INSERT INTO permissions (code, description) VALUES
    ('LTC_APPLICATION_SUBMIT',
     'Submit an LTC application on behalf of self (SELF scope).'),
    ('LTC_APPLICATION_VIEW',
     'View LTC applications in the HR workbench (any employee).'),
    ('LTC_APPLICATION_SCRUTINIZE',
     'Take up scrutiny, return, or recommend an LTC application.'),
    ('LTC_APPLICATION_SANCTION',
     'Sanction or reject a recommended LTC application.')
ON CONFLICT (code) DO NOTHING;

-- Employee self-service
INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('USER',           'LTC_APPLICATION_SUBMIT')
ON CONFLICT DO NOTHING;

-- HR PERS admin: full scrutiny + sanction authority (normal routing sanction too)
INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('HR_ADMIN_PERS',  'LTC_APPLICATION_VIEW'),
    ('HR_ADMIN_PERS',  'LTC_APPLICATION_SCRUTINIZE'),
    ('HR_ADMIN_PERS',  'LTC_APPLICATION_SANCTION')
ON CONFLICT DO NOTHING;

-- HR PERS maker: conflict-routing scrutiny only
INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('HR_MAKER_PERS',  'LTC_APPLICATION_VIEW'),
    ('HR_MAKER_PERS',  'LTC_APPLICATION_SCRUTINIZE')
ON CONFLICT DO NOTHING;

-- HR admin: view + normal/conflict routing sanction
INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('HR_ADMIN',       'LTC_APPLICATION_VIEW'),
    ('HR_ADMIN',       'LTC_APPLICATION_SANCTION')
ON CONFLICT DO NOTHING;

-- Read-only roles
INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('AUDITOR',        'LTC_APPLICATION_VIEW'),
    ('DIRECTOR',       'LTC_APPLICATION_VIEW'),
    ('CMD',            'LTC_APPLICATION_VIEW')
ON CONFLICT DO NOTHING;

-- ---- Sequences -----------------------------------------------------------

CREATE SEQUENCE IF NOT EXISTS ltc_application_ref_seq START 1 INCREMENT 1;

-- ---- Applications table --------------------------------------------------

-- Preserve the incompatible pre-Flyway LTC application model and its dependent
-- family/settlement foreign keys. Never silently reinterpret legacy records.
DO $$
BEGIN
    IF to_regclass('public.ltc_applications') IS NOT NULL THEN
        IF NOT EXISTS (SELECT 1 FROM information_schema.columns
                       WHERE table_schema = 'public' AND table_name = 'ltc_applications'
                         AND column_name = 'application_number')
           OR EXISTS (SELECT 1 FROM information_schema.columns
                      WHERE table_schema = 'public' AND table_name = 'ltc_applications'
                        AND column_name = 'application_ref') THEN
            RAISE EXCEPTION 'V172: unexpected existing LTC application schema; reconciliation required';
        END IF;
        IF EXISTS (SELECT 1 FROM public.ltc_applications) THEN
            RAISE EXCEPTION 'V172: legacy applications contain data; approved data transition required';
        END IF;
        IF to_regclass('public.ltc_applications_legacy') IS NOT NULL
           OR to_regclass('public.ltc_applications_legacy_id_seq') IS NOT NULL THEN
            RAISE EXCEPTION 'V172: legacy archive name already exists';
        END IF;
        ALTER TABLE public.ltc_applications RENAME TO ltc_applications_legacy;
        ALTER TABLE public.ltc_applications_legacy RENAME CONSTRAINT ltc_applications_pkey TO ltc_applications_legacy_pkey;
        ALTER SEQUENCE public.ltc_applications_id_seq RENAME TO ltc_applications_legacy_id_seq;
    END IF;
END $$;

CREATE TABLE ltc_applications (
    id                              BIGSERIAL       PRIMARY KEY,

    -- Human-readable reference (e.g. "LTC-APP/2026/10/000001"), set at first submit
    application_ref                 VARCHAR(60),

    -- Applicant (denormalized employee_code for all query/display paths)
    employee_id                     BIGINT          NOT NULL
        REFERENCES employees(id) ON DELETE RESTRICT,
    employee_code                   VARCHAR(20)     NOT NULL,

    -- Entitlement consumed at sanction (AVAILABLE→RESERVED at submit; RESERVED→CONSUMED at sanction)
    entitlement_id                  BIGINT          NOT NULL
        REFERENCES ltc_entitlement_ledger(id) ON DELETE RESTRICT,

    -- LTC type (must match entitlement_type on the ledger row)
    ltc_type                        VARCHAR(30)     NOT NULL,

    -- Workflow status
    status                          VARCHAR(20)     NOT NULL DEFAULT 'DRAFT',

    -- Authority routing (computed at first submit; immutable afterwards)
    scrutiny_route                  VARCHAR(30)     NOT NULL DEFAULT 'NORMAL',

    -- Journey details (may be updated in DRAFT; captured at submission)
    journey_from                    VARCHAR(300),
    journey_to                      VARCHAR(300),
    journey_start_date              DATE,
    journey_end_date                DATE,

    -- Linked ALMS leave (optional)
    alms_leave_application_id       BIGINT
        REFERENCES leave_applications(id) ON DELETE RESTRICT,

    -- Approved PIMS travellers snapshot (captured at submission)
    travellers_snapshot             JSONB,

    -- Applicant remarks
    application_remarks             TEXT,

    -- Advance window flag (today < entitlement validity start at submit time)
    is_advance                      BOOLEAN         NOT NULL DEFAULT FALSE,

    -- Current scrutiny officer (set when UNDER_SCRUTINY; cleared on return)
    scrutiny_officer_employee_id    BIGINT
        REFERENCES employees(id) ON DELETE RESTRICT,

    -- Linked sanction (set when SANCTIONED; references the LTC-6 sanction row)
    sanction_id                     BIGINT
        REFERENCES ltc_sanction_ledger(id) ON DELETE RESTRICT,

    -- Integration snapshot captured at sanction time (PIMS/ALMS/TA-DA validation results)
    sanction_integration_snapshot   JSONB,

    -- Idempotency guard against double-submit
    submit_idempotency_key          TEXT,

    -- Timestamps
    created_at                      TIMESTAMP       NOT NULL DEFAULT now(),
    submitted_at                    TIMESTAMP,

    -- Optimistic locking
    version                         BIGINT          NOT NULL DEFAULT 0,

    CONSTRAINT uq_ltc_application_ref
        UNIQUE (application_ref),
    CONSTRAINT uq_ltc_application_submit_idempotency
        UNIQUE (submit_idempotency_key),
    CONSTRAINT ck_ltc_application_status CHECK (status IN (
        'DRAFT', 'SUBMITTED', 'UNDER_SCRUTINY', 'RETURNED',
        'RECOMMENDED', 'SANCTIONED', 'REJECTED'
    )),
    CONSTRAINT ck_ltc_application_scrutiny_route CHECK (scrutiny_route IN (
        'NORMAL', 'CONFLICT_HR_ADMIN_PERS', 'CONFLICT_HR_ADMIN'
    )),
    CONSTRAINT ck_ltc_application_ltc_type CHECK (ltc_type IN (
        'HOME_TOWN', 'ANYWHERE_IN_INDIA'
    ))
);

CREATE INDEX idx_ltc_application_employee      ON ltc_applications (employee_id);
CREATE INDEX idx_ltc_application_employee_code ON ltc_applications (employee_code);
CREATE INDEX idx_ltc_application_status        ON ltc_applications (status);
CREATE INDEX idx_ltc_application_entitlement   ON ltc_applications (entitlement_id);

-- ---- Immutable workflow action history -----------------------------------

CREATE TABLE ltc_application_actions (
    id                      BIGSERIAL       PRIMARY KEY,

    application_id          BIGINT          NOT NULL
        REFERENCES ltc_applications(id) ON DELETE RESTRICT,

    action_type             VARCHAR(30)     NOT NULL,

    -- Actor (employee who performed this action)
    actor_employee_id       BIGINT          NOT NULL
        REFERENCES employees(id) ON DELETE RESTRICT,
    actor_employee_code     VARCHAR(20)     NOT NULL,

    -- State transition captured immutably
    from_status             VARCHAR(20)     NOT NULL,
    to_status               VARCHAR(20)     NOT NULL,

    -- Action remarks / return reason / sanction notes
    action_reason           TEXT,

    -- Supplementary data (validation results, sanction reference, etc.)
    supplementary_data      JSONB,

    acted_at                TIMESTAMP       NOT NULL DEFAULT now(),

    CONSTRAINT ck_ltc_action_type CHECK (action_type IN (
        'SUBMIT', 'TAKE_UP_SCRUTINY', 'RETURN', 'RESUBMIT',
        'RECOMMEND', 'SANCTION', 'REJECT'
    ))
);

CREATE INDEX idx_ltc_action_application ON ltc_application_actions (application_id);
CREATE INDEX idx_ltc_action_actor       ON ltc_application_actions (actor_employee_id);
