-- Release 4 completion: returned maker-checker requests and an immutable
-- approved-state timeline for sanctioned scale groups.  Existing V153 rows
-- are deliberately preserved; no group is inferred or backfilled.

ALTER TABLE sanctioned_scale_group_requests
    DROP CONSTRAINT IF EXISTS ck_ssg_req_status;

ALTER TABLE sanctioned_scale_group_requests
    ADD CONSTRAINT ck_ssg_req_status
    CHECK (status IN ('SUBMITTED', 'RETURNED', 'APPROVED', 'REJECTED', 'WITHDRAWN'));

CREATE TABLE IF NOT EXISTS sanctioned_scale_group_as_of (
    id                  BIGSERIAL PRIMARY KEY,
    group_id            BIGINT NOT NULL REFERENCES sanctioned_scale_groups (id),
    effective_start_date DATE NOT NULL,
    effective_end_date   DATE,
    sanctioned_count     INT NOT NULL CHECK (sanctioned_count >= 0),
    source_request_id    BIGINT NOT NULL REFERENCES sanctioned_scale_group_requests (id),
    created_at           TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_ssg_as_of_start UNIQUE (group_id, effective_start_date),
    CONSTRAINT ck_ssg_as_of_dates CHECK (effective_end_date IS NULL OR effective_end_date >= effective_start_date)
);

CREATE INDEX IF NOT EXISTS ix_ssg_as_of_lookup
    ON sanctioned_scale_group_as_of (group_id, effective_start_date, effective_end_date);
