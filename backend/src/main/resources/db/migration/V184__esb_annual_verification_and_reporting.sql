CREATE TABLE esb_annual_verification (
 id BIGSERIAL PRIMARY KEY, esb_master_id BIGINT NOT NULL REFERENCES esb_master(id), verification_year INTEGER NOT NULL,
 window_start_date DATE NOT NULL, window_end_date DATE NOT NULL,
 status VARCHAR(40) NOT NULL CHECK (status IN ('NOTIFICATION_SENT','ACKNOWLEDGED','DISCREPANCY_RAISED','ACKNOWLEDGEMENT_WINDOW_EXPIRED')),
 acknowledgement_timestamp_ist TIMESTAMPTZ, discrepancy_details TEXT, ip_address VARCHAR(45), created_at_ist TIMESTAMPTZ NOT NULL DEFAULT now(), updated_at_ist TIMESTAMPTZ NOT NULL DEFAULT now(),
 UNIQUE(esb_master_id,verification_year)
);
CREATE INDEX idx_esb_annual_verification_status ON esb_annual_verification(verification_year,status,window_end_date);
