-- Approved physical-service-book baseline backfill.  It is deliberately limited to the
-- three verified employee ids and EL; rerunning a restored database is safe because the
-- reconciliation event is unique per baseline.
DO $$
DECLARE
  r RECORD; el_id BIGINT; baseline UUID; balance_id BIGINT; prior_ledger BIGINT; reconciliation_ledger BIGINT;
BEGIN
  SELECT id INTO el_id FROM leave_types WHERE code = 'EL';
  IF el_id IS NULL THEN RAISE EXCEPTION 'Cannot backfill separate EL credit: EL leave type is absent'; END IF;

  -- New baselines are allowed only where both baseline and EL entitlement are absent.
  INSERT INTO leave_baseline_initialization (employee_id, leave_type_id, as_on_date, opening_balance,
      physical_service_book_folio, verification_order_ref, status, entered_by_username, entered_at, approved_by_username, approved_at)
  SELECT v.employee_id, el_id, DATE '2026-10-01', v.total, 'Legacy Balance', 'JCI/Leave/Oct', 'APPROVED', 'SYSTEM_MIGRATION', now(), 'SYSTEM_MIGRATION', now()
  FROM (VALUES (2808::BIGINT, 311::NUMERIC), (2930::BIGINT, 303::NUMERIC)) v(employee_id, total)
  WHERE EXISTS (SELECT 1 FROM employees e WHERE e.id = v.employee_id)
    AND NOT EXISTS (SELECT 1 FROM leave_baseline_initialization b WHERE b.employee_id=v.employee_id AND b.leave_type_id=el_id AND b.as_on_date=DATE '2026-10-01')
    AND NOT EXISTS (SELECT 1 FROM leave_entitlement_balance b WHERE b.employee_id=v.employee_id AND b.leave_type_id=el_id AND b.year=2026);

  FOR r IN SELECT * FROM (VALUES (2794::BIGINT,305::NUMERIC),(2808::BIGINT,311::NUMERIC),(2930::BIGINT,303::NUMERIC)) v(employee_id,total) LOOP
    SELECT baseline_id INTO baseline FROM leave_baseline_initialization WHERE employee_id=r.employee_id AND leave_type_id=el_id AND as_on_date=DATE '2026-10-01';
    IF baseline IS NULL THEN CONTINUE; END IF;
    SELECT id INTO balance_id FROM leave_entitlement_balance WHERE employee_id=r.employee_id AND leave_type_id=el_id AND year=2026;
    IF balance_id IS NULL THEN
      INSERT INTO leave_entitlement_balance (employee_id,leave_type_id,year,opening_balance,current_balance,available_balance,encashable_opening,encashable_current,encashable_available,separate_account_opening,separate_account_current,separate_account_available)
      VALUES (r.employee_id,el_id,2026,300,300,300,300,300,300,r.total-300,r.total-300,r.total-300) RETURNING id INTO balance_id;
    ELSE
      -- Reallocate only the opening component. Current, reservation, encashment and correction movement remains untouched.
      UPDATE leave_entitlement_balance SET
        current_balance=current_balance+(300-opening_balance), available_balance=available_balance+(300-opening_balance),
        encashable_current=encashable_current+(300-encashable_opening), encashable_available=encashable_available+(300-encashable_opening),
        opening_balance=300, encashable_opening=300,
        separate_account_current=separate_account_current+((r.total-300)-separate_account_opening),
        separate_account_available=separate_account_available+((r.total-300)-separate_account_opening),
        separate_account_opening=r.total-300
      WHERE id=balance_id;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM unified_el_reconciliation_event WHERE baseline_id=baseline) THEN
      SELECT id INTO prior_ledger FROM leave_ledger_entries WHERE employee_id=r.employee_id AND leave_type_id=el_id AND source='BASELINE_TAKEON' AND entry_date=DATE '2026-10-01' ORDER BY id DESC LIMIT 1;
      IF prior_ledger IS NULL THEN
        INSERT INTO leave_ledger_entries (employee_id,leave_type_id,entry_date,delta_days,description,source)
        VALUES (r.employee_id,el_id,DATE '2026-10-01',r.total,'Baseline take-on retained by unified EL migration','BASELINE_TAKEON') RETURNING id INTO prior_ledger;
      END IF;
      INSERT INTO leave_ledger_entries (employee_id,leave_type_id,entry_date,delta_days,description,source,correction_of_entry_id)
      VALUES (r.employee_id,el_id,DATE '2026-10-01',0,'Unified EL reconciliation: main 300, separate '||(r.total-300),'UNIFIED_EL_RECONCILIATION',prior_ledger) RETURNING id INTO reconciliation_ledger;
      INSERT INTO unified_el_reconciliation_event (baseline_id,employee_id,leave_type_id,entitlement_balance_id,prior_ledger_entry_id,reconciliation_ledger_entry_id,verified_total_opening,main_el_credit,separate_el_credit)
      VALUES (baseline,r.employee_id,el_id,balance_id,prior_ledger,reconciliation_ledger,r.total,300,r.total-300);
    END IF;
  END LOOP;
END $$;
