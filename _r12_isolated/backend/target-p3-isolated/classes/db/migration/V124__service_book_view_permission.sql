-- Gate C (Leave -> Service Book): the Service Book timeline of ANOTHER employee is Personnel-domain business data, so it gets its own DB-backed, scope-aware permission.
-- It replaces the legacy JWT-claim check hasRole('HR_ADMIN') on GET /api/service-book/{employeeId}/timeline. The employee's own Service Book stays reachable through the SELF rule.
-- SYSTEM_ADMIN / SUPER_ADMIN are deliberately NOT granted it (SYSTEM_ADMIN holds EMPLOYEE_VIEW at ALL_JCI, so that permission is not reused). REGION scope stays inert (fails closed).
INSERT INTO permissions(code, description) VALUES
 ('SERVICE_BOOK_VIEW', 'View another employee''s Service Book timeline (including Leave-linked entries) within the granted scope')
ON CONFLICT (code) DO NOTHING;

-- HR_ADMIN keeps the access the legacy hasRole('HR_ADMIN') gave; the Personnel roles own the Service Book.
INSERT INTO role_permissions(role_code, permission_code) VALUES
 ('HR_ADMIN',      'SERVICE_BOOK_VIEW'),
 ('HR_ADMIN_PERS', 'SERVICE_BOOK_VIEW'),
 ('HR_MAKER_PERS', 'SERVICE_BOOK_VIEW')
ON CONFLICT DO NOTHING;
