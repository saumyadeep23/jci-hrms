-- Reconcile the POST-01 audit event-type allowlist with governed POST-02 through POST-08 events.
--
-- The original constraint permits only CREATE, UPDATE, STATUS_CHANGE, ABOLISH, RESTORE and
-- MIGRATION.  Retain those historical values and add every event emitted by the current post
-- creation, reconciliation, roster and authority workflows.  No audit row is changed or removed.

ALTER TABLE post_audit_event
    DROP CONSTRAINT IF EXISTS ck_post_audit_event_type;

ALTER TABLE post_audit_event
    ADD CONSTRAINT ck_post_audit_event_type CHECK (event_type IN (
        -- Retained POST-01 events
        'CREATE',
        'UPDATE',
        'STATUS_CHANGE',
        'ABOLISH',
        'RESTORE',
        'MIGRATION',

        -- POST-02 identity and creation workflow
        'CREATE_POST_APPROVED',
        'IDENTITY_CHANGE_APPROVED',

        -- POST-05 reconciliation workflow
        'RECON_HOLD_APPROVED',
        'RECON_HOLD_REJECTED',
        'RECON_CLEARANCE_APPROVED',
        'RECON_CLEARANCE_REJECTED',
        'RECON_WITHDRAWN',

        -- POST-06 roster workflow
        'ROSTER_WITHDRAWN',
        'ROSTER_MAPPING_APPROVED',
        'ROSTER_MAPPING_REJECTED',

        -- POST-08 authority workflow
        'AUTHORITY_CONFIGURATION_APPROVED',
        'AUTHORITY_CONFIGURATION_DEASSIGNED',
        'AUTHORITY_REQUEST_WITHDRAWN',
        'AUTHORITY_REQUEST_REJECTED',
        'AUTHORITY_REQUEST_RETURNED'
    ));
