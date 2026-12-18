$ErrorActionPreference = 'Stop'
$previousPassword = $env:PGPASSWORD
$workspace = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..\..'))
try {
    $configuration = Get-ItemProperty 'HKLM:\SYSTEM\CurrentControlSet\Services\JciHrmsBackend\Parameters'
    $settings = @{}
    foreach ($entry in $configuration.AppEnvironmentExtra) {
        $parts = $entry -split '=', 2
        $settings[$parts[0]] = $parts[1]
    }
    $databaseUri = [uri]($settings['SPRING_DATASOURCE_URL'] -replace '^jdbc:', '')
    $env:PGPASSWORD = $settings['SPRING_DATASOURCE_PASSWORD']
    $psql = 'C:\Program Files\PostgreSQL\18\bin\psql.exe'
    $migration = [IO.File]::ReadAllText((Join-Path $workspace 'backend\src\main\resources\db\migration\V295__external_officers_and_reporting_authorities.sql'))
    # Only copied tables inside an isolated schema are altered. Everything is rolled back, including the schema.
    $before = @'
BEGIN;
SET LOCAL lock_timeout='2s';
SET LOCAL statement_timeout='30s';
CREATE SCHEMA hrms_external_validation;
SET LOCAL search_path=hrms_external_validation,public;
DO $$ DECLARE t text;
BEGIN
  FOREACH t IN ARRAY ARRAY['employees','grade_scale_master','employee_employment_categories','departments','ro_master','post_master','functional_role_master',
    'regular_pay_fixations','payroll_monthly_records','leave_balances','leave_ledger_entries','leave_applications','daily_attendance',
    'attendance_regularization_applications','mobile_punches','attendance_biometric_challenges','biometric_enrollments','employee_face_templates',
    'medical_claims','employee_cea_claims','ltc_applications','leave_encashment_application','arrear_bill_lines','employee_loans','cpf_balance_ledgers',
    'cpf_loan_applications','cpf_trust_member_ledger_entries','jcieccs_member'] LOOP
    IF to_regclass('public.'||t) IS NOT NULL THEN
      EXECUTE format('CREATE TABLE hrms_external_validation.%I (LIKE public.%I INCLUDING ALL)',t,t);
    END IF;
  END LOOP;
END $$;
'@
    $after = @'
DO $$ DECLARE cols text; test_employee bigint; blocked boolean;
BEGIN
  SELECT string_agg(quote_ident(column_name),',' ORDER BY ordinal_position) INTO cols
    FROM information_schema.columns WHERE table_schema='public' AND table_name='employees' AND is_generated='NEVER';
  EXECUTE format('INSERT INTO hrms_external_validation.employees(%s) SELECT %s FROM public.employees WHERE deleted_at IS NULL LIMIT 1 RETURNING id',cols,cols) INTO test_employee;
  IF test_employee IS NULL THEN RAISE EXCEPTION 'No personnel fixture available'; END IF;
  UPDATE employees SET external_officer=true,parent_organisation='Schema validation',parent_designation='External officer',
    external_order_reference='TEST',external_order_document='test/order.pdf',external_charge_from=CURRENT_DATE,
    cpf_ac_no=NULL,is_nps_eligible=false,is_eps_eligible=false,is_eps_higher_pension_eligible=false WHERE id=test_employee;
  INSERT INTO employee_employment_categories(employee_id,employment_category) VALUES(test_employee,'EXTERNAL_OFFICER');
  blocked=false;
  BEGIN INSERT INTO leave_balances(employee_id) VALUES(test_employee);
    EXCEPTION WHEN check_violation THEN blocked=true;
  END;
  IF NOT blocked THEN RAISE EXCEPTION 'External leave-benefit guard did not reject the write'; END IF;
  blocked=false;
  BEGIN UPDATE employee_employment_categories SET employment_category='REGULAR' WHERE employee_id=test_employee;
    EXCEPTION WHEN check_violation THEN blocked=true;
  END;
  IF NOT blocked THEN RAISE EXCEPTION 'External classification guard did not reject the write'; END IF;
END $$;
SELECT 'External-officer migration and benefit guards passed in isolated schema' AS validation;
ROLLBACK;
'@
    $sqlPath = Join-Path $workspace 'tmp\external-officer-schema-validation.sql'
    [IO.File]::WriteAllText($sqlPath, $before + [Environment]::NewLine + $migration + [Environment]::NewLine + $after)
    & $psql -X -w -v ON_ERROR_STOP=1 -P pager=off -h $databaseUri.Host -p $databaseUri.Port -U $settings['SPRING_DATASOURCE_USERNAME'] -d $databaseUri.AbsolutePath.TrimStart('/') -f $sqlPath
    if ($LASTEXITCODE -ne 0) { throw 'Schema validation failed. The connection rollback leaves the application schema unchanged.' }
} finally { $env:PGPASSWORD = $previousPassword }
