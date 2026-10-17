-- HR_ADMIN and SYSTEM_ADMIN may administer other users' roles and password-reset requests.
-- Self-role changes are rejected by UserRoleAssignmentService and self administrative resets
-- are rejected by AdminPasswordResetController; this migration grants no self-service bypass.

INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('HR_ADMIN', 'USER_ROLE_ASSIGN'),
    ('HR_ADMIN', 'USER_PASSWORD_RESET')
ON CONFLICT DO NOTHING;
