-- Native tour approval extends existing tour records; no legacy evidence is rewritten.
CREATE SEQUENCE tour_request_ref_seq START WITH 1000;
ALTER TABLE tour_requests
    ADD COLUMN details_json text,
    ADD COLUMN route_json text,
    ADD COLUMN history_json text,
    ADD COLUMN documents_json text,
    ADD COLUMN current_assignee_id bigint REFERENCES employees(id),
    ADD COLUMN route_position integer NOT NULL DEFAULT 0,
    ADD COLUMN submitted_at timestamptz,
    ADD COLUMN approved_at timestamptz,
    ADD COLUMN version bigint NOT NULL DEFAULT 0;
-- Replace only status checks belonging to tour_requests (legacy constraint names vary).
DO $$ DECLARE c record; BEGIN
 FOR c IN SELECT conname FROM pg_constraint WHERE conrelid='tour_requests'::regclass
 AND contype='c' AND pg_get_constraintdef(oid) LIKE '%status%' LOOP
 EXECUTE format('ALTER TABLE tour_requests DROP CONSTRAINT %I', c.conname);
 END LOOP;
END $$;
ALTER TABLE tour_requests ADD CONSTRAINT tour_workflow_status_check CHECK
(status IN ('DRAFT','PENDING_APPROVAL','APPROVED','REJECTED','RETURNED','WITHDRAWN','CANCELLED'));
CREATE INDEX idx_tour_assignee ON tour_requests(current_assignee_id,status) WHERE deleted_at IS NULL;
CREATE INDEX idx_tour_employee_period ON tour_requests(employee_id,start_date,end_date) WHERE deleted_at IS NULL;
ALTER TABLE travel_claims ADD COLUMN tour_request_id bigint REFERENCES tour_requests(id);
CREATE UNIQUE INDEX uq_travel_claim_native_tour ON travel_claims(tour_request_id) WHERE tour_request_id IS NOT NULL;
