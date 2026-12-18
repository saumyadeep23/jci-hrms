#requires -RunAsAdministrator
[CmdletBinding()]
param([switch]$PreviewOnly,[string]$EnvFile='E:/UAT Configuration/hrms-backend.env')
$ErrorActionPreference='Stop'
$oldPassword=$env:PGPASSWORD
$oldConnectTimeout=$env:PGCONNECT_TIMEOUT
try {
    $root=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
    $config=Get-ItemProperty 'HKLM:/SYSTEM/CurrentControlSet/Services/JciHrmsBackend/Parameters'
    $settings=@{}
    function Read-Settings($lines) {
        foreach($line in $lines) { if($line -match '^\s*([^#=\s]+)=(.*)$') { $settings[$Matches[1]]=$Matches[2] } }
    }
    if(Test-Path -LiteralPath $EnvFile){Read-Settings (Get-Content -LiteralPath $EnvFile)}
    foreach($entry in @($config.AppEnvironmentExtra)) {
        if($entry -like '@*'){Read-Settings (Get-Content -LiteralPath $entry.Substring(1))} else {Read-Settings @($entry)}
    }
    foreach($key in @('SPRING_DATASOURCE_URL','SPRING_DATASOURCE_USERNAME','SPRING_DATASOURCE_PASSWORD')) {
        if(-not $settings[$key]){throw "Missing service setting: $key"}
    }
    $dbUri=[uri]($settings['SPRING_DATASOURCE_URL'] -replace '^jdbc:','')
    if($dbUri.Host -notin @('localhost','127.0.0.1','::1')){throw 'Expected the local UAT database.'}
    $port=if($dbUri.Port -gt 0){$dbUri.Port}else{5432}
    $env:PGPASSWORD=$settings['SPRING_DATASOURCE_PASSWORD'];$env:PGCONNECT_TIMEOUT='5'
    $psql='C:/Program Files/PostgreSQL/18/bin/psql.exe'
    $dbArgs=@('-X','-w','-q','-v','ON_ERROR_STOP=1','-P','pager=off','-h',$dbUri.Host,'-p',"$port",'-U',$settings['SPRING_DATASOURCE_USERNAME'],'-d',$dbUri.AbsolutePath.TrimStart('/'))
    $candidateJson=& $psql @dbArgs -At -c "SELECT coalesce(jsonb_agg(to_jsonb(b) ORDER BY b.id),'[]'::jsonb) FROM payroll_batches b WHERE sal_year=2026 AND sal_month=11"
    if($LASTEXITCODE -ne 0 -or -not $candidateJson){throw 'Could not query November payroll batches. No change performed.'}
    $candidates=@(($candidateJson -join "`n") | ConvertFrom-Json)
    if($candidates.Count -ne 1 -or $null -eq $candidates[0].historical_import_id) {
        & $psql @dbArgs -c "SELECT id,batch_no,sal_year,sal_month,status,payment_status,historical_import_id FROM payroll_batches WHERE sal_year=2026 ORDER BY sal_month,id"
        throw 'Expected exactly one imported November 2026 batch. Batch inventory is shown above; no change performed.'
    }
    $batch=$candidates[0]
    $snapshot=ConvertTo-Json -InputObject $batch -Depth 20
    Write-Host "Resolved November 2026: batch $($batch.batch_no), ID $($batch.id), import $($batch.historical_import_id), status $($batch.status), payment $($batch.payment_status), employees $($batch.total_employees)."
    $backup=Join-Path $root ('backups/nov2026-legacy-paid-'+(Get-Date -Format 'yyyyMMdd-HHmmss-fff'))
    New-Item -ItemType Directory -Path $backup | Out-Null
    [IO.File]::WriteAllText((Join-Path $backup 'batch-before.json'),($snapshot -join "`n"),[Text.UTF8Encoding]::new($false))
    $sql=[IO.File]::ReadAllText((Join-Path $PSScriptRoot 'record-nov2026-legacy-payment-20261216.sql'))
    $sql+=$(if($PreviewOnly){"`nROLLBACK;`n"}else{"`nCOMMIT;`n"})
    $sqlPath=Join-Path $backup 'executed.sql'
    [IO.File]::WriteAllText($sqlPath,$sql,[Text.UTF8Encoding]::new($false))
    $actor='Legacy reconciliation / '+[Security.Principal.WindowsIdentity]::GetCurrent().Name
    & $psql @dbArgs -v "actor=$actor" -v "expected_version=$($batch.version)" -v "target_batch_id=$($batch.id)" -v "expected_import_id=$($batch.historical_import_id)" -v "expected_batch_no=$($batch.batch_no)" -f $sqlPath
    if($LASTEXITCODE -ne 0){throw "Legacy reconciliation failed and was rolled back. Before-state backup: $backup"}
    if($PreviewOnly) {Write-Host "PREVIEW ONLY: all changes rolled back. Backup: $backup";return}
    Write-Host "SUCCESS: November 2026 legacy payment recorded as DISBURSED / PAID, actual credit date 30-11-2026. Backup: $backup"
    Write-Host 'No new bank payment, payroll recalculation or contribution-ledger posting was performed. Existing HR/Finance approver identities and dates were retained.'
    Write-Host 'Refresh Payroll Workspace > November 2026 > Reports & Distribution. Salary-slip dispatch is now available; no emails were sent by this script.'
} finally {$env:PGPASSWORD=$oldPassword;$env:PGCONNECT_TIMEOUT=$oldConnectTimeout}
