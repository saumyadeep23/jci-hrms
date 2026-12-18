[CmdletBinding()]
param([string]$EnvFile='E:/UAT Configuration/hrms-backend.env')
$ErrorActionPreference='Stop'
$previousPassword=$env:PGPASSWORD
try {
    $config=Get-ItemProperty 'HKLM:/SYSTEM/CurrentControlSet/Services/JciHrmsBackend/Parameters'
    $settings=@{}
    function Read-Settings($lines) {
        foreach($line in $lines){
            if($line -match '^\s*([^#=\s]+)=(.*)$'){$settings[$Matches[1]]=$Matches[2]}
        }
    }
    if(Test-Path -LiteralPath $EnvFile){Read-Settings (Get-Content -LiteralPath $EnvFile)}
    foreach($entry in @($config.AppEnvironmentExtra)){
        if($entry -like '@*'){Read-Settings (Get-Content -LiteralPath $entry.Substring(1))}
        else{Read-Settings @($entry)}
    }
    foreach($key in @('SPRING_DATASOURCE_URL','SPRING_DATASOURCE_USERNAME','SPRING_DATASOURCE_PASSWORD')){
        if(-not $settings[$key]){throw "Missing service configuration: $key"}
    }
    $dbUri=[uri]($settings['SPRING_DATASOURCE_URL'] -replace '^jdbc:','')
    if($dbUri.Host -notin @('localhost','127.0.0.1','::1')){throw 'Expected local UAT database.'}
    $dbPort=if($dbUri.Port -gt 0){$dbUri.Port}else{5432}
    $env:PGPASSWORD=$settings['SPRING_DATASOURCE_PASSWORD']
    $dbArgs=@('-X','-w','-v','ON_ERROR_STOP=1','-P','pager=off','-h',$dbUri.Host,'-p',"$dbPort",'-U',$settings['SPRING_DATASOURCE_USERNAME'],'-d',$dbUri.AbsolutePath.TrimStart('/'))
    $sql=@'
BEGIN TRANSACTION READ ONLY;
SELECT id, batch_no, sal_year, sal_month, status, run_version, total_employees,
       total_gross, total_deductions, total_net, hr_finalized_at, finance_approved_at,
       disbursed_at, payment_status, historical_import_id
FROM payroll_batches WHERE sal_year=2026 AND sal_month=11 ORDER BY id;
SELECT a.id, a.payroll_batch_id, a.status, a.target_run_version, a.initiated_at, a.completed_at, a.failure_reason
FROM payroll_batch_calculation_attempts a JOIN payroll_batches b ON b.id=a.payroll_batch_id
WHERE b.sal_year=2026 AND b.sal_month=11 ORDER BY a.id;
SELECT id, payroll_run_id, salary_year, salary_month, batch_status, total_expected_amount
FROM jcieccs_collection_batch WHERE salary_year=2026 AND salary_month=11;
SELECT id, event_type, reference_id, event_date, performed_by
FROM jcieccs_lifecycle_event WHERE reference_id='JCIECCS-DEMAND-2026-11-ONCE' ORDER BY id;
COMMIT;
'@
    & 'C:/Program Files/PostgreSQL/18/bin/psql.exe' @dbArgs -c $sql
    if($LASTEXITCODE -ne 0){throw 'Read-only diagnostic failed. No data was changed.'}
} finally {$env:PGPASSWORD=$previousPassword}
