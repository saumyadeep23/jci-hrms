-- VAPT remediation (RVAPT-H1/SEC-015 login throttling, RVAPT-H4 logout invalidation).
-- Durable (survives app restart, correct across multiple ECS tasks) in preference to an
-- in-memory-only counter. All three columns are nullable/zero-defaulted so existing rows and
-- existing code paths that do not yet set them behave exactly as before this migration.

ALTER TABLE application_users
    ADD COLUMN failed_login_attempts INT NOT NULL DEFAULT 0,
    ADD COLUMN locked_until TIMESTAMPTZ NULL,
    -- Any JWT whose issued-at time is before this value is rejected, even if otherwise valid and
    -- unexpired - see TokenValidAfterValidator. Set on logout/password change so a captured token
    -- stops working immediately rather than riding out its remaining TTL.
    ADD COLUMN token_valid_after TIMESTAMPTZ NULL;
