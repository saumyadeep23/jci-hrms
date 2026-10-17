ALTER TABLE leave_applications
    ADD COLUMN outstation_intent BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN outstation_departure_at TIMESTAMP WITH TIME ZONE,
    ADD COLUMN outstation_return_at TIMESTAMP WITH TIME ZONE,
    ADD COLUMN outstation_address VARCHAR(500),
    ADD COLUMN outstation_contact VARCHAR(100);

CREATE TABLE station_leave_requests (
    id BIGSERIAL PRIMARY KEY,
    employee_id BIGINT NOT NULL REFERENCES employees(id),
    linked_leave_application_id BIGINT UNIQUE REFERENCES leave_applications(id),
    departure_at TIMESTAMP WITH TIME ZONE NOT NULL,
    return_at TIMESTAMP WITH TIME ZONE NOT NULL,
    outstation_address VARCHAR(500) NOT NULL,
    contact_details VARCHAR(100) NOT NULL,
    purpose VARCHAR(1000) NOT NULL,
    status VARCHAR(30) NOT NULL,
    deemed_granted BOOLEAN NOT NULL DEFAULT FALSE,
    decided_by_employee_id BIGINT REFERENCES employees(id),
    decision_remarks VARCHAR(1000),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted_at TIMESTAMP WITH TIME ZONE,
    CONSTRAINT ck_station_leave_dates CHECK (return_at > departure_at),
    CONSTRAINT ck_station_leave_status CHECK (status IN
        ('DRAFT', 'PENDING_VERIFICATION', 'BALANCE_HELD', 'SANCTIONED', 'REJECTED', 'CANCELLED'))
);

CREATE INDEX idx_station_leave_employee_dates
    ON station_leave_requests(employee_id, departure_at, return_at)
    WHERE deleted_at IS NULL;

COMMENT ON TABLE station_leave_requests IS
    'Non-debit headquarters departure permission/intimation. It never changes a leave balance.';
