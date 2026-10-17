-- Documentary verification authority is distinct from configuration and content access.
-- No role receives this permission automatically; approved scoped assignment is required.
INSERT INTO permissions (code, description) VALUES
 ('PERSONAL_FILE_VERIFY', 'Verify or reject e-Personal File documentary evidence in assigned personnel scope')
ON CONFLICT (code) DO NOTHING;
