-- V178: LTC application proforma fields — Advance declaration + Any Place in India destination
--
-- Status: NOT YET APPLIED to the operational jcihrms database.
--
-- Purpose:
--   The JCI "Application for Availing LTC" proforma asks the employee to declare whether an
--   advance is required (a travel-cost advance request) — distinct from the existing
--   is_advance column, which is a SYSTEM-COMPUTED flag (true when submitted before the
--   entitlement period opens) used by the frozen submit() window logic. Both are kept;
--   neither is renamed, to avoid disturbing frozen behaviour.
--
--   "Place to be visited" (free text, required only when the employee selects "Any Place in
--   India" rather than "Home Town") is captured separately from journey_to, which remains the
--   itinerary's final destination place name.
--
-- Flyway head after this migration: V178.
-- ============================================================================

ALTER TABLE ltc_applications
    ADD COLUMN advance_requested   BOOLEAN,
    ADD COLUMN place_to_be_visited VARCHAR(300);
