$ErrorActionPreference = 'Stop'
$workspace = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..\..'))
$postgresBin = 'C:\Program Files\PostgreSQL\18\bin'
$testRoot = Join-Path $workspace ('tmp\external-pg-' + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $testRoot | Out-Null
$listener = [Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback, 0)
$listener.Start()
$port = $listener.LocalEndpoint.Port
$listener.Stop()
$started = $false
try {
    & (Join-Path $postgresBin 'initdb.exe') -D (Join-Path $testRoot 'data') -U external_test -A trust --no-locale -E UTF8 *> (Join-Path $testRoot 'initdb.log')
    if ($LASTEXITCODE -ne 0) { throw "Isolated PostgreSQL initialisation failed; inspect $testRoot\initdb.log" }
    & (Join-Path $postgresBin 'pg_ctl.exe') -D (Join-Path $testRoot 'data') -l (Join-Path $testRoot 'postgres.log') -o "-h 127.0.0.1 -p $port" -w start
    if ($LASTEXITCODE -ne 0) { throw 'Isolated PostgreSQL startup failed' }
    $started = $true
    $fixture = @'
CREATE TABLE employees(id bigint PRIMARY KEY,employee_code text,cpf_ac_no varchar(20) NOT NULL,deleted_at timestamptz,
    is_nps_eligible boolean NOT NULL DEFAULT true,is_eps_eligible boolean NOT NULL DEFAULT false,is_eps_higher_pension_eligible boolean NOT NULL DEFAULT false);
CREATE TABLE grade_scale_master(scale_code varchar(50) PRIMARY KEY);
CREATE TABLE employee_employment_categories(id bigserial PRIMARY KEY,employee_id bigint NOT NULL,employment_category varchar(30) NOT NULL,
    CONSTRAINT employee_employment_categories_employment_category_check CHECK(employment_category IN ('REGULAR','CASUAL','CONTRACTUAL','OUTSOURCED')));
CREATE TABLE departments(id bigint PRIMARY KEY);
CREATE TABLE ro_master(id bigint PRIMARY KEY);
CREATE TABLE post_master(id bigint PRIMARY KEY);
CREATE TABLE functional_role_master(role_id uuid PRIMARY KEY);
CREATE TABLE leave_balances(id bigserial PRIMARY KEY,employee_id bigint NOT NULL);
CREATE TABLE payroll_monthly_records(id bigserial PRIMARY KEY,employee_id bigint NOT NULL);
CREATE TABLE medical_claims(id bigserial PRIMARY KEY,employee_id bigint NOT NULL);
CREATE TABLE cpf_balance_ledgers(id bigserial PRIMARY KEY,employee_id bigint NOT NULL);
INSERT INTO employees(id,employee_code,cpf_ac_no) VALUES(1,'EXT-TEST','INITIAL'),(2,'REGULAR-TEST','REGULAR');
INSERT INTO grade_scale_master VALUES('E9');
'@
    $migration = [IO.File]::ReadAllText((Join-Path $workspace 'backend\src\main\resources\db\migration\V295__external_officers_and_reporting_authorities.sql'))
    $checks = @'
UPDATE employees SET external_officer=true,parent_organisation='Test CPSE',parent_designation='Director',external_order_reference='TEST',
    external_order_document='order.pdf',external_charge_from=CURRENT_DATE,external_tada_scale_code='E9',cpf_ac_no=NULL,
    is_nps_eligible=false,is_eps_eligible=false,is_eps_higher_pension_eligible=false WHERE id=1;
INSERT INTO employee_employment_categories(employee_id,employment_category) VALUES(1,'EXTERNAL_OFFICER'),(2,'REGULAR');
INSERT INTO functional_role_master VALUES('00000000-0000-0000-0000-000000000001');
INSERT INTO employee_reporting_authorities(employee_id,purpose,authority_type,role_id,valid_from,order_reference,created_by)
    VALUES(2,'REPORTING','FUNCTIONAL_ROLE','00000000-0000-0000-0000-000000000001',CURRENT_DATE,'VO-CVO','TEST');
DO $$ DECLARE blocked boolean; t text;
BEGIN
    FOREACH t IN ARRAY ARRAY['leave_balances','payroll_monthly_records','medical_claims','cpf_balance_ledgers'] LOOP
        blocked=false;
        BEGIN EXECUTE format('INSERT INTO %I(employee_id) VALUES(1)',t);
            EXCEPTION WHEN check_violation THEN blocked=true;
        END;
        IF NOT blocked THEN RAISE EXCEPTION 'External benefit guard failed for %',t; END IF;
    END LOOP;
    blocked=false;
    BEGIN UPDATE employee_employment_categories SET employment_category='REGULAR' WHERE employee_id=1;
        EXCEPTION WHEN check_violation THEN blocked=true;
    END;
    IF NOT blocked THEN RAISE EXCEPTION 'External category guard failed'; END IF;
    blocked=false;
    BEGIN UPDATE employees SET cpf_ac_no=NULL WHERE id=2;
        EXCEPTION WHEN check_violation THEN blocked=true;
    END;
    IF NOT blocked THEN RAISE EXCEPTION 'Regular employee CPF constraint was weakened'; END IF;
    blocked=false;
    BEGIN UPDATE employees SET verified_external_email='unverified@parent.gov.in' WHERE id=1;
        EXCEPTION WHEN check_violation THEN blocked=true;
    END;
    IF NOT blocked THEN RAISE EXCEPTION 'Unverified external email guard failed'; END IF;
END $$;
SELECT 'PASS: migration, VO-to-CVO role mapping, benefit guards, category and verification constraints' AS validation;
'@
    $sqlPath = Join-Path $testRoot 'validate.sql'
    [IO.File]::WriteAllText($sqlPath, $fixture + [Environment]::NewLine + $migration + [Environment]::NewLine + $checks)
    & (Join-Path $postgresBin 'psql.exe') -X -w -v ON_ERROR_STOP=1 -P pager=off -h 127.0.0.1 -p $port -U external_test -d postgres -f $sqlPath
    if ($LASTEXITCODE -ne 0) { throw 'External-officer migration validation failed in the isolated test database' }
} finally {
    if ($started) { & (Join-Path $postgresBin 'pg_ctl.exe') -D (Join-Path $testRoot 'data') -m immediate -w stop }
}
