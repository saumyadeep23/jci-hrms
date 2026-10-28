-- Payments & Remittance Workspace - corrects two gaps found in review of V272-V274:
--
-- 1. Confirmed payment status must never be overwritten by opening a duplicate-payment investigation.
--    remittance_items.status previously had the investigating code path itself set status directly to
--    'UNDER_INVESTIGATION', clobbering a durable PAID/FAILED fact. under_investigation is now a
--    SEPARATE flag: status stays whatever it was confirmed as; this flag independently freezes further
--    action (resubmit/release/posting-retry/new-allocation) until a human resolves it with evidence.
--
-- 2. A duplicate-payment exception must freeze the WHOLE liability's history, not just the one item
--    the late/conflicting event happened to name - including an allocation that was released and a new
--    one later created for the same (source_type, source_id). source_type/source_id are denormalized
--    onto the exception row so it can be queried and enforced liability-wide, not item-wide.
ALTER TABLE remittance_items
    ADD COLUMN under_investigation BOOLEAN NOT NULL DEFAULT false;

ALTER TABLE remittance_duplicate_payment_exceptions
    ADD COLUMN source_type VARCHAR(40),
    ADD COLUMN source_id BIGINT;

UPDATE remittance_duplicate_payment_exceptions e
    SET source_type = i.source_type, source_id = i.source_id
    FROM remittance_items i
    WHERE i.id = e.item_id;

ALTER TABLE remittance_duplicate_payment_exceptions
    ALTER COLUMN source_type SET NOT NULL,
    ALTER COLUMN source_id SET NOT NULL;

CREATE INDEX idx_remittance_dup_exceptions_liability ON remittance_duplicate_payment_exceptions (source_type, source_id);
