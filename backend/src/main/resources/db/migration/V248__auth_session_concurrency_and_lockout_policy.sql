-- Session-concurrency and account-lockout controls.
--
-- auth_sessions is the server-side session record backing "single active session per user":
-- user id, a unique session/token identifier (the minted JWT's own "jti" claim - see
-- LocalJwtMinter/AuthSessionValidator), issued/last-activity/expiry/revoked timestamps, IP,
-- user-agent, and status. The partial unique index below is the correctness backstop for
-- concurrent login attempts (LoginAuthService also checks first, for a fast/friendly rejection,
-- but a simultaneous pair of requests can both pass that check before either commits - this
-- index is what guarantees only one of them can ever insert an ACTIVE row for the same user).
CREATE TABLE auth_sessions (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES application_users(id),
    session_token_id VARCHAR(64) NOT NULL UNIQUE,
    issued_at TIMESTAMPTZ NOT NULL,
    last_activity_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    revoked_at TIMESTAMPTZ NULL,
    revoked_reason VARCHAR(40) NULL,
    ip_address VARCHAR(45) NULL,
    user_agent VARCHAR(500) NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_auth_sessions_status CHECK (status IN ('ACTIVE', 'REVOKED', 'EXPIRED'))
);

CREATE INDEX ix_auth_sessions_user_id ON auth_sessions(user_id);

-- At most one ACTIVE row per user, enforced by the database itself (not just application code).
CREATE UNIQUE INDEX ux_auth_sessions_one_active_per_user ON auth_sessions(user_id) WHERE status = 'ACTIVE';

-- Supersedes the VAPT-H1 fixed threshold-5/15-minute-timed-lockout columns added by V241
-- (failed_login_attempts is kept and reused; locked_until/its auto-expiry semantics are retired
-- in favour of an explicit, admin/password-reset-unlockable LOCKED account status - see
-- UserAccountStatus, ApplicationUser.recordFailedLoginAttempt/unlock, LoginAuthService). Nothing
-- else in this schema ever read locked_until outside ApplicationUser/LoginAuthService themselves.
ALTER TABLE application_users
    DROP COLUMN locked_until,
    -- Anchors the rolling failure-count window (hrms.auth.lockout.failure-window-minutes): a
    -- failure older than the window no longer counts toward the warning/lock thresholds.
    ADD COLUMN failed_attempts_window_started_at TIMESTAMPTZ NULL,
    -- Idempotency guard so the 7th-attempt warning email is sent exactly once per streak, even
    -- if the account keeps failing past it (8th, 9th, ...) before either locking or resetting.
    ADD COLUMN warning_email_sent_at TIMESTAMPTZ NULL,
    -- When the account was locked (10th consecutive failure, or an administrator action) - used
    -- for the lock-notification email and the admin account-security view.
    ADD COLUMN locked_at TIMESTAMPTZ NULL;

-- Admin account-security action: unlock a LOCKED account (mandatory reason, audited, notifies the
-- employee) and force-revoke a user's active session - see AdminAccountSecurityController. Same
-- grant pattern as USER_PASSWORD_RESET (V99/V149): SYSTEM_ADMIN and HR_ADMIN only.
INSERT INTO permissions (code, description) VALUES
    ('USER_UNLOCK', 'Unlock a locked HRMS account and force-revoke its active session');

INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('SYSTEM_ADMIN', 'USER_UNLOCK'),
    ('HR_ADMIN', 'USER_UNLOCK');
