CREATE TABLE permanent_address_change_requests (
 id BIGSERIAL PRIMARY KEY, request_number VARCHAR(30) NOT NULL UNIQUE, employee_id BIGINT NOT NULL REFERENCES employees(id),
 current_snapshot TEXT NOT NULL, requested_payload TEXT NOT NULL, reason TEXT NOT NULL, evidence_document_id BIGINT NOT NULL REFERENCES employee_documents(id),
 status VARCHAR(20) NOT NULL, raised_by BIGINT NOT NULL REFERENCES employees(id), raised_at TIMESTAMPTZ NOT NULL,
 reviewed_by BIGINT REFERENCES employees(id), reviewed_at TIMESTAMPTZ, review_remarks TEXT, created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
 updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP, version BIGINT NOT NULL DEFAULT 0,
 CONSTRAINT ck_permanent_address_request_status CHECK (status IN ('PENDING','APPROVED','REJECTED','WITHDRAWN'))
);
CREATE UNIQUE INDEX uq_permanent_address_request_pending ON permanent_address_change_requests(employee_id) WHERE status = 'PENDING';
CREATE INDEX ix_permanent_address_request_queue ON permanent_address_change_requests(status, employee_id, raised_at DESC);
