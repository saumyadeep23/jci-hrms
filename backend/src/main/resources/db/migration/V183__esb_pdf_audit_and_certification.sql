CREATE TABLE esb_pdf_download_audit (
 id BIGSERIAL PRIMARY KEY, esb_master_id BIGINT NOT NULL REFERENCES esb_master(id), part_number VARCHAR(10) NOT NULL,
 downloaded_by VARCHAR(150) NOT NULL, user_designation VARCHAR(200), download_timestamp_ist TIMESTAMPTZ NOT NULL DEFAULT now(), ip_address VARCHAR(45), checksum_sha256 VARCHAR(64) NOT NULL
);
CREATE TABLE esb_certification_log (
 id BIGSERIAL PRIMARY KEY, esb_master_id BIGINT NOT NULL REFERENCES esb_master(id), certification_type VARCHAR(40) NOT NULL,
 certifying_officer_id VARCHAR(150) NOT NULL, certifying_officer_name VARCHAR(255) NOT NULL, certifying_officer_designation VARCHAR(200), esign_reference_no VARCHAR(150), certification_timestamp_ist TIMESTAMPTZ NOT NULL DEFAULT now()
);
