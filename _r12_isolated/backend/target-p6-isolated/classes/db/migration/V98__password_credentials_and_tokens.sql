-- Password-based login (separate concern from account provisioning - see UserInvitation/
-- user_invitations for that). Additive only; never touches V1-V97.
--
-- password_credentials: exactly one row per application_users.id (unique FK), storing only a
-- PasswordEncoder hash - never plaintext, never on the employees/application_users tables
-- themselves.
--
-- password_credential_tokens: generalizes user_invitations' token pattern (SecureRandom + SHA-256,
-- hash-only persistence) to cover both initial password setup and forgot-password reset via a
-- single `purpose` column, instead of duplicating the whole table per purpose.

CREATE TABLE password_credentials (
    id              BIGSERIAL PRIMARY KEY,
    user_id         BIGINT NOT NULL UNIQUE REFERENCES application_users(id),
    password_hash   VARCHAR(255) NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    version_no      BIGINT NOT NULL DEFAULT 0
);

CREATE TABLE password_credential_tokens (
    id                   BIGSERIAL PRIMARY KEY,
    user_id              BIGINT NOT NULL REFERENCES application_users(id),
    purpose              VARCHAR(30) NOT NULL,
    initiated_by_user_id BIGINT REFERENCES application_users(id),
    token_hash           VARCHAR(128) NOT NULL,
    status               VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    issued_at            TIMESTAMPTZ NOT NULL DEFAULT now(),
    expires_at           TIMESTAMPTZ NOT NULL,
    used_at              TIMESTAMPTZ,
    revoked_by_user_id   BIGINT REFERENCES application_users(id),
    revoked_at           TIMESTAMPTZ,
    version_no           BIGINT NOT NULL DEFAULT 0
);

CREATE INDEX idx_password_credential_tokens_user ON password_credential_tokens (user_id, purpose);

-- Same backstop as uq_user_invitations_active_token: a token hash must be unique among tokens
-- that can still be consumed (status = PENDING).
CREATE UNIQUE INDEX uq_password_credential_tokens_active ON password_credential_tokens (token_hash) WHERE status = 'PENDING';
