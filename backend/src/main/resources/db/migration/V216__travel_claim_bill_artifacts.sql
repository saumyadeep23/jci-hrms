CREATE TABLE travel_claim_bill_artifacts (
    id BIGSERIAL PRIMARY KEY,
    claim_id BIGINT NOT NULL REFERENCES travel_claims(id),
    calculation_snapshot_id BIGINT NOT NULL REFERENCES travel_claim_calculation_snapshots(id),
    calculation_snapshot_version INTEGER NOT NULL,
    content_hash VARCHAR(128) NOT NULL,
    generated_at TIMESTAMPTZ NOT NULL,
    downloaded_by_employee_id BIGINT NOT NULL REFERENCES employees(id),
    downloaded_by_username VARCHAR(100) NOT NULL,
    downloaded_at TIMESTAMPTZ NOT NULL,
    pdf_content BYTEA NOT NULL
);
CREATE INDEX ix_travel_claim_bill_artifact_claim_snapshot ON travel_claim_bill_artifacts(claim_id, calculation_snapshot_id);
