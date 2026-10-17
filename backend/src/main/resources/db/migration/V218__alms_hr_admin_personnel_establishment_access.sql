-- ALMS workspace access alignment.
-- HR_ADMIN, HR_ADMIN_PERS and HR_ADMIN_EST may operate the attendance-period workspace.
-- The immutable snapshot, readiness validation and reopen maker/checker safeguards remain enforced
-- by AttendancePeriodService; this migration only assigns the required operational permissions.

INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('HR_ADMIN',      'ATTENDANCE_PERIOD_VIEW'),
    ('HR_ADMIN',      'ATTENDANCE_PERIOD_PREPARE'),
    ('HR_ADMIN',      'ATTENDANCE_PERIOD_FINALISE'),
    ('HR_ADMIN',      'ATTENDANCE_PERIOD_REOPEN_REQUEST'),
    ('HR_ADMIN',      'ATTENDANCE_PERIOD_REOPEN_APPROVE'),
    ('HR_ADMIN_EST',  'ATTENDANCE_PERIOD_VIEW'),
    ('HR_ADMIN_EST',  'ATTENDANCE_PERIOD_PREPARE'),
    ('HR_ADMIN_EST',  'ATTENDANCE_PERIOD_FINALISE'),
    ('HR_ADMIN_EST',  'ATTENDANCE_PERIOD_REOPEN_REQUEST'),
    ('HR_ADMIN_EST',  'ATTENDANCE_PERIOD_REOPEN_APPROVE')
ON CONFLICT DO NOTHING;
