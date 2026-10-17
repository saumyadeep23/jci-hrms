-- V155: ALMS_UNIFIED_EL_RECONCILIATION — abolish the encashable/enjoyable EL split
--
-- Problem A: leave_entitlement_balance rows created by the old baseline take-on set
--   encashable_available = encashable_portion (e.g. 111) instead of the full balance (164).
--   The encashment engine's LEGACY path read encashable_available as the authority, so
--   an employee with 164 days total could only encash against 111 (and then the 50% cap
--   was applied to 111, not 164 — a double restriction).
--
-- Fix A: for every EL row in leave_entitlement_balance still holding the old split
--   (identified by enjoyable_available > 0 OR encashable_available < available_balance),
--   move the enjoyable portion into the encashable columns so encashable_* = full balance,
--   while zeroing enjoyable_*. The credited_days constraint is preserved throughout:
--   Note: leave_entitlement_balance has no authority_state column — rows are identified
--   purely by data shape.
--     credited_days = encashable_credited + enjoyable_credited (DB CHECK constraint)
--   After: encashable_credited = credited_days, enjoyable_credited = 0.
--   reserved and used columns are untouched (no open transactions expected at go-live).
--
-- Problem B: the baseline take-on service only created leave_entitlement_balance rows,
--   not leave_balances rows. The balance dashboard reads CL/HPL/RH from leave_balances.
--   Those types showed as '—' in the GUI even though baseline rows existed.
--
-- Fix B: seed a leave_balances LEGACY row for every baseline that has no matching row
--   in leave_balances, excluding EL (which is shown via the unified EL pool endpoint).
--
-- Additional: drop the ck_leave_baseline_el_split CHECK constraint (it required
--   opening_encashable_el + opening_enjoyable_el = opening_balance, which is no longer
--   meaningful — new baselines set both to 0 by default). Mark the two split columns
--   DEPRECATED with a comment so they are never repurposed.
--
-- Safe to run multiple times: all updates are idempotent (WHERE guards re-execution).

-- ── Fix A: merge enjoyable_* into encashable_* for EL rows still holding the old split ──
--
-- leave_entitlement_balance has no authority_state column; we identify split rows
-- purely by their data: enjoyable_available > 0 means the enjoyable portion was
-- explicitly stored, and encashable_available < available_balance means the encashable
-- column holds only part of the total. Either condition proves the row was seeded with
-- the old split logic. Rows already correctly unified (encashable = full balance,
-- enjoyable = 0) satisfy neither condition and are untouched, making this idempotent.

UPDATE leave_entitlement_balance leb
SET
    encashable_opening   = opening_balance,
    encashable_current   = current_balance,
    encashable_available = available_balance,
    -- Satisfies the credited_days CHECK: encashable_credited + enjoyable_credited = credited_days
    -- Baseline rows never set credited_days (stays 0), so 0 = 0 + 0 always holds.
    encashable_credited  = credited_days,
    enjoyable_opening    = 0,
    enjoyable_current    = 0,
    enjoyable_available  = 0,
    enjoyable_credited   = 0
WHERE
    leave_type_id = (SELECT id FROM leave_types WHERE code = 'EL' LIMIT 1)
    AND (enjoyable_available > 0 OR encashable_available < available_balance);

-- ── Fix B: seed leave_balances rows for baselines not yet in leave_balances ──

INSERT INTO leave_balances (employee_id, leave_type_id, year, credited_days,
    used_days, reserved_days, authority_state, buffer_days, reserved_buffer_days,
    projection_version, updated_at)
SELECT
    lb.employee_id,
    lb.leave_type_id,
    EXTRACT(YEAR FROM lb.as_on_date)::INTEGER AS year,
    lb.opening_balance  AS credited_days,
    0,      -- used_days
    0,      -- reserved_days
    'LEGACY',
    0,      -- buffer_days
    0,      -- reserved_buffer_days
    0,      -- projection_version (will be bumped by @Version on first update)
    NOW()
FROM leave_baseline_initialization lb
WHERE
    -- Skip EL — its balance is displayed via the statutory entitlement pool endpoint
    lb.leave_type_id NOT IN (SELECT id FROM leave_types WHERE code = 'EL')
    -- Skip any type that already has a leave_balances row for that employee+type+year
    AND NOT EXISTS (
        SELECT 1
        FROM leave_balances b
        WHERE b.employee_id   = lb.employee_id
          AND b.leave_type_id = lb.leave_type_id
          AND b.year          = EXTRACT(YEAR FROM lb.as_on_date)::INTEGER
    );

-- ── Clean up: drop the now-meaningless EL split CHECK on leave_baseline_initialization ──

ALTER TABLE leave_baseline_initialization
    DROP CONSTRAINT IF EXISTS ck_leave_baseline_el_split;

-- ── Mark split columns as deprecated so they are never reused ──

COMMENT ON COLUMN leave_baseline_initialization.opening_encashable_el
    IS 'DEPRECATED (ALMS_UNIFIED_EL_RECONCILIATION V155): the encashable/enjoyable split is abolished. Column retained for historical audit records only — always 0 for new baselines.';

COMMENT ON COLUMN leave_baseline_initialization.opening_enjoyable_el
    IS 'DEPRECATED (ALMS_UNIFIED_EL_RECONCILIATION V155): the encashable/enjoyable split is abolished. Column retained for historical audit records only — always 0 for new baselines.';
