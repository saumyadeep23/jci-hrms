-- Some environments received the ESB application code before the original
-- V183 migration was recorded.  PDF downloads are audited in the same
-- transaction as the generated document, so a missing audit table turns an
-- otherwise valid PDF into an HTTP 500 response.  Keep this repair additive
-- and idempotent: it is safe both for fully migrated databases and for those
-- that missed V183.
CREATE TABLE IF NOT EXISTS esb_pdf_download_audit (
    id BIGSERIAL PRIMARY KEY,
    esb_master_id BIGINT NOT NULL REFERENCES esb_master(id),
    part_number VARCHAR(10) NOT NULL,
    downloaded_by VARCHAR(150) NOT NULL,
    user_designation VARCHAR(200),
    download_timestamp_ist TIMESTAMPTZ NOT NULL DEFAULT now(),
    ip_address VARCHAR(45),
    checksum_sha256 VARCHAR(64) NOT NULL
);

CREATE TABLE IF NOT EXISTS esb_certification_log (
    id BIGSERIAL PRIMARY KEY,
    esb_master_id BIGINT NOT NULL REFERENCES esb_master(id),
    certification_type VARCHAR(40) NOT NULL,
    certifying_officer_id VARCHAR(150) NOT NULL,
    certifying_officer_name VARCHAR(255) NOT NULL,
    certifying_officer_designation VARCHAR(200),
    esign_reference_no VARCHAR(150),
    certification_timestamp_ist TIMESTAMPTZ NOT NULL DEFAULT now()
);
