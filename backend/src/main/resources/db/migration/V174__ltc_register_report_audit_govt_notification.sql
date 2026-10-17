-- V174: LTC-9 — Register, Reporting, Audit & Government Rule Administration
--
-- Read-only views of existing LTC tables for register/reporting/audit.
-- New table: ltc_govt_notifications (special government relaxations/extensions).
-- New permissions: LTC_REGISTER_VIEW, LTC_REPORT_VIEW, LTC_AUDIT_VIEW,
--                  LTC_GOVT_NOTIFICATION_SUBMIT, LTC_GOVT_NOTIFICATION_APPROVE.
--
-- NOT applied to operational jcihrms.
-- Flyway head after this migration: V174.
-- ============================================================================

-- ---- New permissions -------------------------------------------------------

INSERT INTO permissions (code, description) VALUES
    ('LTC_REGISTER_VIEW',
     'View the LTC application register with search/filter and export.'),
    ('LTC_REPORT_VIEW',
     'View LTC HR summary reports and dashboard (no financial/reimbursement data).'),
    ('LTC_AUDIT_VIEW',
     'Read-only end-to-end LTC audit trail and history.'),
    ('LTC_GOVT_NOTIFICATION_SUBMIT',
     'Submit a Government LTC notification/relaxation/extension for maker-checker approval.'),
    ('LTC_GOVT_NOTIFICATION_APPROVE',
     'Approve or reject a Government LTC notification submission.')
ON CONFLICT (code) DO NOTHING;

-- HR Admin Pers: maker for govt notifications, full LTC visibility
INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('HR_ADMIN_PERS', 'LTC_REGISTER_VIEW'),
    ('HR_ADMIN_PERS', 'LTC_REPORT_VIEW'),
    ('HR_ADMIN_PERS', 'LTC_AUDIT_VIEW'),
    ('HR_ADMIN_PERS', 'LTC_GOVT_NOTIFICATION_SUBMIT')
ON CONFLICT DO NOTHING;

-- HR Admin: checker for govt notifications, full LTC visibility
INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('HR_ADMIN', 'LTC_REGISTER_VIEW'),
    ('HR_ADMIN', 'LTC_REPORT_VIEW'),
    ('HR_ADMIN', 'LTC_AUDIT_VIEW'),
    ('HR_ADMIN', 'LTC_GOVT_NOTIFICATION_APPROVE'),
    ('HR_ADMIN', 'LTC_GOVT_NOTIFICATION_SUBMIT')
ON CONFLICT DO NOTHING;

-- HR Maker Pers: conflict-resolution role gets register/report/audit read
INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('HR_MAKER_PERS', 'LTC_REGISTER_VIEW'),
    ('HR_MAKER_PERS', 'LTC_REPORT_VIEW'),
    ('HR_MAKER_PERS', 'LTC_AUDIT_VIEW')
ON CONFLICT DO NOTHING;

-- Read-only roles
INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('AUDITOR',  'LTC_REGISTER_VIEW'),
    ('AUDITOR',  'LTC_REPORT_VIEW'),
    ('AUDITOR',  'LTC_AUDIT_VIEW'),
    ('DIRECTOR', 'LTC_REGISTER_VIEW'),
    ('DIRECTOR', 'LTC_REPORT_VIEW'),
    ('DIRECTOR', 'LTC_AUDIT_VIEW'),
    ('CMD',      'LTC_REGISTER_VIEW'),
    ('CMD',      'LTC_REPORT_VIEW'),
    ('CMD',      'LTC_AUDIT_VIEW')
ON CONFLICT DO NOTHING;

-- ---- LTC Government Notification table ------------------------------------
--
-- Captures special Government notifications/relaxations/extensions (e.g., COVID
-- carry-forward extensions, block period changes by DoPT circular).
--
-- INVARIANTS:
--   - Does NOT create additional entitlement; entitlement engine still governs.
--   - Does NOT overwrite original block/policy history; superseded rows kept as SUPERSEDED.
--   - Maker-checker workflow: DRAFT → SUBMITTED → APPROVED/REJECTED.
--   - An APPROVED notification may be SUPERSEDED by a newer notification.
--   - A notification may be REVOKED by HR (with justification).

CREATE SEQUENCE IF NOT EXISTS ltc_govt_notification_ref_seq START 1 INCREMENT 1;

CREATE TABLE ltc_govt_notifications (
    id                          BIGSERIAL       PRIMARY KEY,

    -- Human-readable reference (e.g., "LTC-GN/2026/10/000001")
    notification_ref            VARCHAR(60)     UNIQUE,

    -- Official notification details
    notification_no             VARCHAR(200)    NOT NULL,
    notification_date           DATE            NOT NULL,
    title                       VARCHAR(500)    NOT NULL,

    -- Issuing authority description (free text — not FK, to avoid coupling)
    issuing_authority           VARCHAR(300)    NOT NULL,

    -- Effective date range of this notification
    effective_from              DATE            NOT NULL,
    effective_to                DATE,

    -- Human-readable description of applicability (who this applies to)
    applicability               TEXT,

    -- If this relates to a specific LTC block
    affected_block_start_year   INTEGER,
    affected_block_end_year     INTEGER,

    -- If this extends a block period (e.g., COVID extension)
    original_block_end_date     DATE,
    extended_until_date         DATE,

    -- Nature of the relaxation/extension/modification
    nature_of_relaxation        TEXT            NOT NULL,

    -- Document reference (hyperlink, DOPT circular no., etc.)
    document_ref                VARCHAR(500),

    -- Internal remarks
    remarks                     TEXT,

    -- Lifecycle
    status                      VARCHAR(20)     NOT NULL DEFAULT 'DRAFT',

    -- Self-reference for versioning: if this notification supersedes a previous one
    superseded_by_id            BIGINT
        REFERENCES ltc_govt_notifications(id) ON DELETE RESTRICT,

    -- Maker-checker fields
    submitted_by                BIGINT          NOT NULL,
    submitted_at                TIMESTAMP,
    reviewed_by                 BIGINT,
    reviewed_at                 TIMESTAMP,
    review_remarks              TEXT,
    revoked_by                  BIGINT,
    revoked_at                  TIMESTAMP,
    revocation_remarks          TEXT,

    -- Optimistic locking
    version                     BIGINT          NOT NULL DEFAULT 0,

    created_at                  TIMESTAMP       NOT NULL DEFAULT now(),
    updated_at                  TIMESTAMP       NOT NULL DEFAULT now(),

    CONSTRAINT ck_ltc_govt_notif_status CHECK (status IN (
        'DRAFT', 'SUBMITTED', 'APPROVED', 'REJECTED', 'SUPERSEDED', 'REVOKED'
    )),
    CONSTRAINT ck_ltc_govt_notif_dates CHECK (
        effective_to IS NULL OR effective_to >= effective_from
    ),
    CONSTRAINT ck_ltc_govt_notif_block CHECK (
        (affected_block_start_year IS NULL) = (affected_block_end_year IS NULL)
    ),
    CONSTRAINT ck_ltc_govt_notif_extension CHECK (
        (original_block_end_date IS NULL AND extended_until_date IS NULL)
        OR (original_block_end_date IS NOT NULL AND extended_until_date IS NOT NULL
            AND extended_until_date > original_block_end_date)
    )
);

CREATE INDEX idx_ltc_govt_notif_status       ON ltc_govt_notifications (status);
CREATE INDEX idx_ltc_govt_notif_effective    ON ltc_govt_notifications (effective_from, effective_to);
CREATE INDEX idx_ltc_govt_notif_block        ON ltc_govt_notifications (affected_block_start_year, affected_block_end_year);

-- ---- Indexes for register/report performance --------------------------------

-- Register: search by employee_code across applications
CREATE INDEX IF NOT EXISTS idx_ltc_apps_emp_code
    ON ltc_applications (employee_code);

-- Register: filter by status
CREATE INDEX IF NOT EXISTS idx_ltc_apps_status_submitted
    ON ltc_applications (status, submitted_at DESC);

-- Register: block-period filter via entitlement ledger
CREATE INDEX IF NOT EXISTS idx_ltc_ent_block
    ON ltc_entitlement_ledger (block_start_year, block_end_year);
