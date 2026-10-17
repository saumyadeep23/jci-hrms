-- V158: Compliance hardening for R&P Rules Foundation (Release 6)
-- Adds predecessor_id to track the amendment version chain.
-- Other controls (cross-cadre hard block, explicit feeder-scale matching, overlap evaluation
-- for unapproved requests, DPC as organisational scope) are enforced at the service layer
-- and require no additional schema changes.
--
-- Status: NOT YET APPLIED to operational jcihrms.
-- Apply only after V157 is the confirmed head on that instance.

ALTER TABLE post_rp_promotion_rule_sets
    ADD COLUMN IF NOT EXISTS predecessor_id BIGINT
        REFERENCES post_rp_promotion_rule_sets (id);

CREATE INDEX IF NOT EXISTS ix_rp_rule_predecessor
    ON post_rp_promotion_rule_sets (predecessor_id)
    WHERE predecessor_id IS NOT NULL;
