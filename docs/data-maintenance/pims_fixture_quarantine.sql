-- PIMS TEST-FIXTURE QUARANTINE (controlled dev-data maintenance; NOT a Flyway migration and never run automatically).
--
-- Usage (dry run prints the classification and rolls back; execute commits only if every assertion passes):
--   docker exec -i jci-hrms-local-db psql -U jcihrms_admin -d jcihrms -v ON_ERROR_STOP=1 -v execute=0 \
--        -v exp_emp=2495 -v exp_dept=486 -v exp_desig=449 -v exp_genuine_emp=201 -f - < pims_fixture_quarantine.sql
-- Requires V116. Idempotent: only rows still classified GENUINE that the deterministic classifier proves to be fixtures are touched.
--
-- WHAT IT DOES: marks fixture employees / departments / designations data_classification = 'TEST_FIXTURE'; employees with an operational status are set INACTIVE
-- (existing domain status; RETIRED/other non-operational statuses are left as they are); fixture departments and designations are deactivated with the existing
-- soft-delete semantics (deleted_at, is_active = false); fixture application users are DISABLED.
-- WHAT IT NEVER TOUCHES: leave_ledger_entries, leave_balances, daily_attendance, late_penalty_reversal_*, late_condonation_*, payroll, any genuine row, any trigger, any FK.

\set QUIET on
BEGIN;
SET LOCAL lock_timeout = '10s';

DO $$ BEGIN
  IF current_database() NOT IN ('jcihrms') AND current_database() !~ '^jcihrms_(test|it_.*)$' THEN
    RAISE EXCEPTION 'REFUSED: unexpected database % (allowed: the shared dev DB jcihrms, or a disposable jcihrms_test / jcihrms_it_* clone)', current_database();
  END IF;
  IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_name = 'employees' AND column_name = 'data_classification') THEN
    RAISE EXCEPTION 'REFUSED: V116 (data_classification) is not applied';
  END IF;
END $$;

CREATE TEMP TABLE _p (exp_emp int, exp_dept int, exp_desig int, exp_genuine_emp int, do_execute boolean) ON COMMIT DROP;
INSERT INTO _p VALUES (:exp_emp, :exp_dept, :exp_desig, :exp_genuine_emp, (:execute = 1));

-- ---------------------------------------------------------------- deterministic classification (no dates, no id ranges alone)
CREATE TEMP TABLE _dept ON COMMIT DROP AS
SELECT d.id, d.code, d.name,
  CASE
    WHEN d.id IN (41,42,43,44,45,46,49,50) AND d.code IN ('01001','01100','01200','01300','01500','02000','01000','01400') AND d.data_classification = 'GENUINE' THEN 'GENUINE'
    WHEN (d.name ~ '^(LC Dept|LP Dept|LO Dept|LO Other|E2E Dept|No HoD Dept|P[234] Concurrency Dept|P[234] Dept|P[234] Rev Dept) [0-9]+$' AND d.code ~ '^(LC|LP|LO|LX|E2|NH|P2C|P3C|P4C|P4R)[0-9]+$')
      OR (d.name = 'JCIECCS Concurrency Test Dept' AND d.code ~ '^JECCSCONC') THEN 'CONFIRMED_FIXTURE'
    ELSE 'AMBIGUOUS' END cls
FROM departments d;

CREATE TEMP TABLE _desig ON COMMIT DROP AS
SELECT g.id, g.title,
  CASE
    WHEN g.id BETWEEN 150 AND 203 AND g.code ~ '^[0-9]{4}$' AND g.data_classification = 'GENUINE' THEN 'GENUINE'
    WHEN g.code IS NULL AND (g.title ~ '^(LC Officer|LP Officer|LO Officer|E2E Officer|P[234] Concurrency Officer|P[234] Officer|P[234] Rev Officer) [0-9]+$' OR g.title = 'JCIECCS Concurrency Test Officer') THEN 'CONFIRMED_FIXTURE'
    ELSE 'AMBIGUOUS' END cls
FROM designations g;

CREATE TEMP TABLE _emp ON COMMIT DROP AS
SELECT e.id, e.employee_code, e.status,
  CASE
    WHEN e.employee_code ~ '^EMP-(E2A|E2M|E2S|E2W|JECCSCONC|LCA|LCF|LCH|LCM|LCN|LCP|LCQ|LCR|LCS|LCX|LOA|LOB|LOC|LOP|LOQ|LOR|LOX|LPA|LPB|LPC|LPD|LPN|LPW|ORP|P2A|P2C|P2L|P3A|P3M|P3P|P3V|P4A|P4P|P4S|P4V)-[0-9]+$'
         AND dp.cls = 'CONFIRMED_FIXTURE' AND dg.cls = 'CONFIRMED_FIXTURE' THEN 'CONFIRMED_FIXTURE'
    -- LatePenaltyCondonationIT's LWP fixture (LPN) was attached to the FIRST existing department/designation (test bug: departments.findAll().get(0)); the employee is a fixture, the master is not
    WHEN e.employee_code ~ '^EMP-LPN-[0-9]+$' AND dp.cls IN ('GENUINE','CONFIRMED_FIXTURE') AND dg.cls IN ('GENUINE','CONFIRMED_FIXTURE') THEN 'CONFIRMED_FIXTURE'
    WHEN e.employee_code !~ '^EMP-' AND dp.cls = 'GENUINE' AND dg.cls = 'GENUINE' THEN 'GENUINE'
    ELSE 'AMBIGUOUS' END cls
FROM employees e JOIN _dept dp ON dp.id = e.department_id JOIN _desig dg ON dg.id = e.designation_id;

-- ---------------------------------------------------------------- dry-run report
\echo === CLASSIFICATION
SELECT 'employees' m, cls, count(*) FROM _emp GROUP BY cls UNION ALL SELECT 'departments', cls, count(*) FROM _dept GROUP BY cls UNION ALL SELECT 'designations', cls, count(*) FROM _desig GROUP BY cls ORDER BY 1,2;
\echo === AMBIGUOUS (first rows)
SELECT 'employee' m, employee_code v FROM _emp WHERE cls='AMBIGUOUS' UNION ALL SELECT 'department', code||' '||name FROM _dept WHERE cls='AMBIGUOUS' UNION ALL SELECT 'designation', id||' '||title FROM _desig WHERE cls='AMBIGUOUS' LIMIT 20;
\echo === ALREADY QUARANTINED / STILL TO QUARANTINE
SELECT 'employees to quarantine' k, count(*) FROM employees e JOIN _emp c ON c.id=e.id WHERE c.cls='CONFIRMED_FIXTURE' AND e.data_classification='GENUINE'
UNION ALL SELECT 'employees already quarantined', count(*) FROM employees WHERE data_classification='TEST_FIXTURE'
UNION ALL SELECT 'departments to quarantine', count(*) FROM departments d JOIN _dept c ON c.id=d.id WHERE c.cls='CONFIRMED_FIXTURE' AND d.data_classification='GENUINE'
UNION ALL SELECT 'designations to quarantine', count(*) FROM designations g JOIN _desig c ON c.id=g.id WHERE c.cls='CONFIRMED_FIXTURE' AND g.data_classification='GENUINE'
UNION ALL SELECT 'fixture employees ACTIVE-like now', count(*) FROM employees e JOIN _emp c ON c.id=e.id WHERE c.cls='CONFIRMED_FIXTURE' AND e.status IN ('ACTIVE','ON_PROBATION','ON_LEAVE')
UNION ALL SELECT 'fixture application users (non-disabled)', count(*) FROM application_users a JOIN _emp c ON c.id=a.employee_id WHERE c.cls='CONFIRMED_FIXTURE' AND a.status <> 'DISABLED'
UNION ALL SELECT 'ACTIVE role assignments of fixtures', count(*) FROM user_role_assignments u JOIN application_users a ON a.id=u.user_id JOIN _emp c ON c.id=a.employee_id WHERE c.cls='CONFIRMED_FIXTURE' AND u.revoked_at IS NULL
UNION ALL SELECT 'functional-role assignments of fixtures', count(*) FROM employee_functional_role_assignment f JOIN _emp c ON c.id=f.employee_id WHERE c.cls='CONFIRMED_FIXTURE'
UNION ALL SELECT 'post incumbencies of fixtures', count(*) FROM post_incumbency i JOIN _emp c ON c.id=i.employee_id WHERE c.cls='CONFIRMED_FIXTURE'
UNION ALL SELECT 'leave ledger rows of fixtures', count(*) FROM leave_ledger_entries l JOIN _emp c ON c.id=l.employee_id WHERE c.cls='CONFIRMED_FIXTURE'
UNION ALL SELECT 'leave ledger rows of genuine', count(*) FROM leave_ledger_entries l JOIN _emp c ON c.id=l.employee_id WHERE c.cls='GENUINE'
UNION ALL SELECT 'leave balances of fixtures', count(*) FROM leave_balances l JOIN _emp c ON c.id=l.employee_id WHERE c.cls='CONFIRMED_FIXTURE'
UNION ALL SELECT 'attendance rows of fixtures', count(*) FROM daily_attendance l JOIN _emp c ON c.id=l.employee_id WHERE c.cls='CONFIRMED_FIXTURE'
UNION ALL SELECT 'V114 requests of fixtures', count(*) FROM late_penalty_reversal_requests l JOIN _emp c ON c.id=l.employee_id WHERE c.cls='CONFIRMED_FIXTURE'
UNION ALL SELECT 'V115 monthly cases of fixtures', count(*) FROM late_condonation_records l JOIN _emp c ON c.id=l.employee_id WHERE c.cls='CONFIRMED_FIXTURE';

-- ---------------------------------------------------------------- safety assertions (any failure aborts and rolls back everything)
DO $$
DECLARE p _p%ROWTYPE; n int;
BEGIN
  SELECT * INTO p FROM _p;
  SELECT count(*) INTO n FROM _emp WHERE cls='AMBIGUOUS';      IF n > 0 THEN RAISE EXCEPTION 'ABORT: % AMBIGUOUS employees', n; END IF;
  SELECT count(*) INTO n FROM _dept WHERE cls='AMBIGUOUS';     IF n > 0 THEN RAISE EXCEPTION 'ABORT: % AMBIGUOUS departments', n; END IF;
  SELECT count(*) INTO n FROM _desig WHERE cls='AMBIGUOUS';    IF n > 0 THEN RAISE EXCEPTION 'ABORT: % AMBIGUOUS designations', n; END IF;
  SELECT count(*) INTO n FROM employees;                       IF n <> (SELECT count(*) FROM _emp) THEN RAISE EXCEPTION 'ABORT: employees without a resolvable department/designation'; END IF;
  SELECT count(*) INTO n FROM _emp WHERE cls='CONFIRMED_FIXTURE';  IF n <> p.exp_emp THEN RAISE EXCEPTION 'ABORT: fixture employees % <> expected %', n, p.exp_emp; END IF;
  SELECT count(*) INTO n FROM _dept WHERE cls='CONFIRMED_FIXTURE'; IF n <> p.exp_dept THEN RAISE EXCEPTION 'ABORT: fixture departments % <> expected %', n, p.exp_dept; END IF;
  SELECT count(*) INTO n FROM _desig WHERE cls='CONFIRMED_FIXTURE'; IF n <> p.exp_desig THEN RAISE EXCEPTION 'ABORT: fixture designations % <> expected %', n, p.exp_desig; END IF;
  SELECT count(*) INTO n FROM _emp WHERE cls='GENUINE';        IF n <> p.exp_genuine_emp THEN RAISE EXCEPTION 'ABORT: genuine employees % <> expected %', n, p.exp_genuine_emp; END IF;
  SELECT count(*) INTO n FROM _dept WHERE cls='GENUINE';       IF n <> 8 THEN RAISE EXCEPTION 'ABORT: genuine departments % <> 8', n; END IF;
  SELECT count(*) INTO n FROM _desig WHERE cls='GENUINE';      IF n <> 54 THEN RAISE EXCEPTION 'ABORT: genuine designations % <> 54', n; END IF;
  -- cross-checks: no genuine record may reference a fixture master, and no fixture may be a genuine authority / post holder
  SELECT count(*) INTO n FROM employees e JOIN _emp c ON c.id=e.id WHERE c.cls='GENUINE' AND (e.department_id IN (SELECT id FROM _dept WHERE cls<>'GENUINE') OR e.designation_id IN (SELECT id FROM _desig WHERE cls<>'GENUINE'));
  IF n > 0 THEN RAISE EXCEPTION 'ABORT: % genuine employees reference fixture masters', n; END IF;
  SELECT count(*) INTO n FROM post_master WHERE department_id IN (SELECT id FROM _dept WHERE cls<>'GENUINE') OR designation_id IN (SELECT id FROM _desig WHERE cls<>'GENUINE'); IF n > 0 THEN RAISE EXCEPTION 'ABORT: posts reference fixture masters'; END IF;
  SELECT count(*) INTO n FROM designations WHERE department_id IN (SELECT id FROM _dept WHERE cls<>'GENUINE') AND id IN (SELECT id FROM _desig WHERE cls='GENUINE'); IF n > 0 THEN RAISE EXCEPTION 'ABORT: genuine designation under fixture department'; END IF;
  SELECT count(*) INTO n FROM leave_sanction_rules WHERE department_id IN (SELECT id FROM _dept WHERE cls<>'GENUINE'); IF n > 0 THEN RAISE EXCEPTION 'ABORT: sanction rules reference fixture departments'; END IF;
  SELECT count(*) INTO n FROM employee_functional_role_assignment f JOIN _emp c ON c.id=f.employee_id WHERE c.cls<>'GENUINE' AND f.is_active; IF n > 0 THEN RAISE EXCEPTION 'ABORT: % active functional-role assignments held by fixtures', n; END IF;
  SELECT count(*) INTO n FROM post_incumbency i JOIN _emp c ON c.id=i.employee_id WHERE c.cls<>'GENUINE'; IF n > 0 THEN RAISE EXCEPTION 'ABORT: fixtures hold post incumbencies'; END IF;
  SELECT count(*) INTO n FROM user_role_assignments u JOIN application_users a ON a.id=u.user_id JOIN _emp c ON c.id=a.employee_id WHERE c.cls<>'GENUINE' AND u.revoked_at IS NULL; IF n > 0 THEN RAISE EXCEPTION 'ABORT: % active role assignments held by fixtures', n; END IF;
END $$;

-- immutable-history fingerprints taken BEFORE the change
CREATE TEMP TABLE _fp ON COMMIT DROP AS
SELECT (SELECT count(*) FROM leave_ledger_entries) ledger_n, (SELECT md5(string_agg(id||':'||employee_id||':'||delta_days||':'||source, ',' ORDER BY id)) FROM leave_ledger_entries) ledger_md5,
       (SELECT count(*) FROM leave_balances) bal_n, (SELECT count(*) FROM daily_attendance) att_n, (SELECT count(*) FROM late_penalty_reversal_requests) v114_n,
       (SELECT count(*) FROM late_condonation_records) v115_n,
       (SELECT count(*) FROM employees WHERE data_classification='GENUINE') genuine_emp_n,
       (SELECT md5(string_agg(e.id||':'||e.status||':'||e.department_id||':'||e.designation_id, ',' ORDER BY e.id)) FROM employees e JOIN _emp c ON c.id=e.id WHERE c.cls='GENUINE') genuine_emp_md5,
       (SELECT md5(string_agg(d.id||':'||d.code||':'||d.name||':'||coalesce(d.deleted_at::text,''), ',' ORDER BY d.id)) FROM departments d JOIN _dept c ON c.id=d.id WHERE c.cls='GENUINE') genuine_dept_md5,
       (SELECT md5(string_agg(g.id||':'||coalesce(g.code,'')||':'||g.title||':'||coalesce(g.deleted_at::text,''), ',' ORDER BY g.id)) FROM designations g JOIN _desig c ON c.id=g.id WHERE c.cls='GENUINE') genuine_desig_md5;

-- ---------------------------------------------------------------- the quarantine (only when execute = 1)
\if :execute
  \echo === EXECUTING QUARANTINE
  UPDATE employees e SET data_classification = 'TEST_FIXTURE', status = CASE WHEN e.status IN ('ACTIVE','ON_PROBATION','ON_LEAVE') THEN 'INACTIVE' ELSE e.status END
   FROM _emp c WHERE c.id = e.id AND c.cls = 'CONFIRMED_FIXTURE' AND e.data_classification = 'GENUINE';
  UPDATE departments d SET data_classification = 'TEST_FIXTURE', is_active = false, deleted_at = COALESCE(d.deleted_at, now())
   FROM _dept c WHERE c.id = d.id AND c.cls = 'CONFIRMED_FIXTURE' AND d.data_classification = 'GENUINE';
  UPDATE designations g SET data_classification = 'TEST_FIXTURE', is_active = false, deleted_at = COALESCE(g.deleted_at, now())
   FROM _desig c WHERE c.id = g.id AND c.cls = 'CONFIRMED_FIXTURE' AND g.data_classification = 'GENUINE';
  UPDATE application_users a SET status = 'DISABLED' FROM _emp c WHERE c.id = a.employee_id AND c.cls = 'CONFIRMED_FIXTURE' AND a.status <> 'DISABLED';

  DO $$
  DECLARE f _fp%ROWTYPE; n int;
  BEGIN
    SELECT * INTO f FROM _fp;
    IF (SELECT count(*) FROM leave_ledger_entries) <> f.ledger_n OR (SELECT md5(string_agg(id||':'||employee_id||':'||delta_days||':'||source, ',' ORDER BY id)) FROM leave_ledger_entries) IS DISTINCT FROM f.ledger_md5 THEN RAISE EXCEPTION 'ABORT: ledger changed'; END IF;
    IF (SELECT count(*) FROM leave_balances) <> f.bal_n OR (SELECT count(*) FROM daily_attendance) <> f.att_n OR (SELECT count(*) FROM late_penalty_reversal_requests) <> f.v114_n OR (SELECT count(*) FROM late_condonation_records) <> f.v115_n THEN RAISE EXCEPTION 'ABORT: history row counts changed'; END IF;
    IF (SELECT md5(string_agg(e.id||':'||e.status||':'||e.department_id||':'||e.designation_id, ',' ORDER BY e.id)) FROM employees e JOIN _emp c ON c.id=e.id WHERE c.cls='GENUINE') IS DISTINCT FROM f.genuine_emp_md5 THEN RAISE EXCEPTION 'ABORT: genuine employees changed'; END IF;
    IF (SELECT md5(string_agg(d.id||':'||d.code||':'||d.name||':'||coalesce(d.deleted_at::text,''), ',' ORDER BY d.id)) FROM departments d JOIN _dept c ON c.id=d.id WHERE c.cls='GENUINE') IS DISTINCT FROM f.genuine_dept_md5 THEN RAISE EXCEPTION 'ABORT: genuine departments changed'; END IF;
    IF (SELECT md5(string_agg(g.id||':'||coalesce(g.code,'')||':'||g.title||':'||coalesce(g.deleted_at::text,''), ',' ORDER BY g.id)) FROM designations g JOIN _desig c ON c.id=g.id WHERE c.cls='GENUINE') IS DISTINCT FROM f.genuine_desig_md5 THEN RAISE EXCEPTION 'ABORT: genuine designations changed'; END IF;
    SELECT count(*) INTO n FROM employees e JOIN _emp c ON c.id=e.id WHERE c.cls='CONFIRMED_FIXTURE' AND (e.data_classification <> 'TEST_FIXTURE' OR e.status IN ('ACTIVE','ON_PROBATION','ON_LEAVE')); IF n > 0 THEN RAISE EXCEPTION 'ABORT: % fixture employees still operational', n; END IF;
    SELECT count(*) INTO n FROM departments d JOIN _dept c ON c.id=d.id WHERE c.cls='CONFIRMED_FIXTURE' AND (d.data_classification <> 'TEST_FIXTURE' OR d.deleted_at IS NULL); IF n > 0 THEN RAISE EXCEPTION 'ABORT: fixture departments still active'; END IF;
    SELECT count(*) INTO n FROM designations g JOIN _desig c ON c.id=g.id WHERE c.cls='CONFIRMED_FIXTURE' AND (g.data_classification <> 'TEST_FIXTURE' OR g.deleted_at IS NULL); IF n > 0 THEN RAISE EXCEPTION 'ABORT: fixture designations still active'; END IF;
    IF (SELECT count(*) FROM employees WHERE data_classification='GENUINE') <> (SELECT count(*) FROM _emp WHERE cls='GENUINE') THEN RAISE EXCEPTION 'ABORT: unexpected genuine employee count'; END IF;
  END $$;
  \echo === ASSERTIONS PASSED - COMMIT
  COMMIT;
\else
  \echo === DRY RUN - NOTHING CHANGED (ROLLBACK)
  ROLLBACK;
\endif
