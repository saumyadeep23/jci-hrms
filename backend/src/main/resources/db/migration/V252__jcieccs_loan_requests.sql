-- Employee self-service JCIECCS loan/restructure/top-up requests (merged "Loans & Advances" dashboard,
-- section 5). This table only ever records a REQUEST; approval executes the existing createLoan/
-- restructure/topUp services and stamps resulting_loan_id back onto the row - jcieccs_loan/
-- jcieccs_loan_schedule are never written to directly from here.
CREATE SEQUENCE IF NOT EXISTS jcieccs_loan_request_seq START WITH 1 INCREMENT BY 1;

CREATE TABLE jcieccs_loan_request (
    id                        BIGSERIAL PRIMARY KEY,
    request_no                VARCHAR(30) NOT NULL UNIQUE,
    member_id                 BIGINT NOT NULL REFERENCES jcieccs_member(id),
    employee_id               BIGINT NOT NULL REFERENCES employees(id),
    request_type              VARCHAR(20) NOT NULL CHECK (request_type IN ('NEW_LOAN', 'RESTRUCTURE', 'TOPUP')),
    product_id                BIGINT REFERENCES jcieccs_loan_product(id),
    target_loan_id             BIGINT REFERENCES jcieccs_loan(id),
    requested_amount          NUMERIC(14, 2),
    requested_tenure_months   INTEGER,
    reason                    VARCHAR(500),
    status                    VARCHAR(20) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED', 'WITHDRAWN')),
    resulting_loan_id         BIGINT REFERENCES jcieccs_loan(id),
    submitted_by_employee_id  BIGINT NOT NULL REFERENCES employees(id),
    submitted_at              TIMESTAMPTZ NOT NULL,
    reviewed_by_employee_id   BIGINT REFERENCES employees(id),
    reviewed_at               TIMESTAMPTZ,
    review_remarks            VARCHAR(1000),
    effective_date            DATE,
    version                   BIGINT NOT NULL DEFAULT 0,
    created_at                TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at                TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_jcieccs_loan_request_new_loan_product CHECK (
        (request_type = 'NEW_LOAN' AND product_id IS NOT NULL AND target_loan_id IS NULL)
        OR (request_type IN ('RESTRUCTURE', 'TOPUP') AND target_loan_id IS NOT NULL AND product_id IS NULL)
    ),
    CONSTRAINT chk_jcieccs_loan_request_topup_amount CHECK (
        (request_type = 'TOPUP' AND requested_amount IS NOT NULL)
        OR (request_type <> 'TOPUP')
    )
);

CREATE INDEX idx_jcieccs_loan_request_employee ON jcieccs_loan_request (employee_id, submitted_at DESC);
CREATE INDEX idx_jcieccs_loan_request_status ON jcieccs_loan_request (status, submitted_at DESC);

-- At most one PENDING request per member for a given NEW_LOAN product, or per target loan for a
-- RESTRUCTURE/TOPUP - enforced at the DB so a concurrent duplicate submission is rejected, not just
-- caught by an application-level existsBy... check that could race.
CREATE UNIQUE INDEX uq_jcieccs_loan_request_pending_product
    ON jcieccs_loan_request (member_id, request_type, product_id)
    WHERE status = 'PENDING' AND product_id IS NOT NULL;

CREATE UNIQUE INDEX uq_jcieccs_loan_request_pending_target_loan
    ON jcieccs_loan_request (target_loan_id, request_type)
    WHERE status = 'PENDING' AND target_loan_id IS NOT NULL;
