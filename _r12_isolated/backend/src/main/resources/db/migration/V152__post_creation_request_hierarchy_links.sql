-- V152 – Post Creation/Identity-Change requests carry proposed hierarchy links.
--
-- PostMaster already has operational_reporting_post_id, administrative_reporting_post_id
-- and accepting_authority_post_id (deployed with POST-01).  These three columns store
-- the *proposed* values a maker submits as part of a CREATE_POST or IDENTITY_CHANGE
-- request so the checker can approve them in a single atomic transaction.
--
-- All three are nullable:
--   • proposed_operational_reporting_post_id:  mandatory for every post except the
--     current HEAD_OF_ORGANISATION (enforced by PostHierarchyLinkValidator, not DB).
--   • proposed_administrative_reporting_post_id: always optional.
--   • proposed_accepting_authority_post_id:      always optional.

ALTER TABLE post_creation_requests
    ADD COLUMN IF NOT EXISTS proposed_operational_reporting_post_id    BIGINT
        REFERENCES post_master(id),
    ADD COLUMN IF NOT EXISTS proposed_administrative_reporting_post_id  BIGINT
        REFERENCES post_master(id),
    ADD COLUMN IF NOT EXISTS proposed_accepting_authority_post_id       BIGINT
        REFERENCES post_master(id);

CREATE INDEX IF NOT EXISTS ix_pcr_op_reporting_post
    ON post_creation_requests(proposed_operational_reporting_post_id)
    WHERE proposed_operational_reporting_post_id IS NOT NULL;
