INSERT INTO permissions (code, description) VALUES
    ('USER_PASSWORD_RESET', 'Initiate password reset for another HRMS user');

INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('SYSTEM_ADMIN', 'USER_PASSWORD_RESET');
