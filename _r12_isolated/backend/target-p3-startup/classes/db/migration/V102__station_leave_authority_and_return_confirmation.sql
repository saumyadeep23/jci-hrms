-- Additive lifecycle/audit support. Historical Station Leave rows are not rewritten.
ALTER TABLE station_leave_requests
    ADD COLUMN reporting_authority_id BIGINT REFERENCES employees(id),
    ADD COLUMN return_confirmed_at TIMESTAMP WITH TIME ZONE,
    ADD COLUMN return_confirmed_by_employee_id BIGINT REFERENCES employees(id),
    ADD COLUMN return_confirmation_remarks VARCHAR(1000);

ALTER TABLE station_leave_requests DROP CONSTRAINT ck_station_leave_status;
ALTER TABLE station_leave_requests ADD CONSTRAINT ck_station_leave_status CHECK (status IN
    ('DRAFT', 'PENDING_VERIFICATION', 'BALANCE_HELD', 'SANCTIONED',
     'RETURN_CONFIRMED', 'REJECTED', 'CANCELLED'));

CREATE INDEX idx_station_leave_reporting_authority
    ON station_leave_requests(reporting_authority_id, status)
    WHERE deleted_at IS NULL;

ALTER TABLE leave_application_actions DROP CONSTRAINT ck_leave_application_actions_action_type;
ALTER TABLE leave_application_actions ADD CONSTRAINT ck_leave_application_actions_action_type
    CHECK (action_type IN ('SUBMIT', 'RECOMMEND_FORWARD', 'SANCTION', 'REJECT', 'CANCEL'));

-- Employee Log business visibility is deliberately Personnel-only. SYSTEM_ADMIN is not granted it.
INSERT INTO permissions(code, description) VALUES
    ('EMPLOYEE_LOG_VIEW', 'View another employee Employee Log within assigned Personnel scope')
ON CONFLICT (code) DO NOTHING;

INSERT INTO role_permissions(role_code, permission_code) VALUES
    ('HR_ADMIN_PERS', 'EMPLOYEE_LOG_VIEW'),
    ('HR_MAKER_PERS', 'EMPLOYEE_LOG_VIEW')
ON CONFLICT DO NOTHING;
