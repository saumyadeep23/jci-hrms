[CmdletBinding()]
param([string]$EnvFile='E:/UAT Configuration/hrms-backend.env')
$ErrorActionPreference='Stop'
$root=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
$previousPassword=$env:PGPASSWORD
$previousTimeout=$env:PGCONNECT_TIMEOUT
$reportPath=$null
try {
    $config=Get-ItemProperty 'HKLM:/SYSTEM/CurrentControlSet/Services/JciHrmsBackend/Parameters'
    $settings=@{}
    function Read-Settings($lines) {
        foreach($line in $lines) {
            if($line -match '^\s*([^#=\s]+)=(.*)$') {$settings[$Matches[1]]=$Matches[2]}
        }
    }
    if(Test-Path -LiteralPath $EnvFile) {Read-Settings (Get-Content -LiteralPath $EnvFile)}
    foreach($entry in @($config.AppEnvironmentExtra)) {
        if($entry -like '@*') {Read-Settings (Get-Content -LiteralPath $entry.Substring(1))}
        else {Read-Settings @($entry)}
    }
    foreach($key in @('SPRING_DATASOURCE_URL','SPRING_DATASOURCE_USERNAME','SPRING_DATASOURCE_PASSWORD')) {
        if(-not $settings[$key]) {throw "Missing service configuration: $key"}
    }
    $dbUri=[uri]($settings['SPRING_DATASOURCE_URL'] -replace '^jdbc:','')
    if($dbUri.Host -notin @('localhost','127.0.0.1','::1')) {throw 'Expected local UAT database.'}
    $dbPort=if($dbUri.Port -gt 0) {$dbUri.Port} else {5432}
    $env:PGPASSWORD=$settings['SPRING_DATASOURCE_PASSWORD']
    $env:PGCONNECT_TIMEOUT='5'
    $dbArgs=@('-X','-w','-q','-A','-t','-v','ON_ERROR_STOP=1','-h',$dbUri.Host,'-p',"$dbPort",
        '-U',$settings['SPRING_DATASOURCE_USERNAME'],'-d',$dbUri.AbsolutePath.TrimStart('/'))
    $rawReport=& 'C:/Program Files/PostgreSQL/18/bin/psql.exe' @dbArgs -f (Join-Path $PSScriptRoot 'inspect-cpf-payroll-sep-nov2026-20261216.sql')
    if($LASTEXITCODE -ne 0) {throw 'CPF read-only inspection failed. No data was changed.'}
    $jsonText=($rawReport -join "`n").Trim()
    $report=ConvertFrom-Json -InputObject $jsonText
    if($report.reportVersion -ne 1 -or $report.readOnly -ne $true) {throw 'Unexpected inspection report. No data was changed.'}
    $outputDirectory=Join-Path $root 'backups'
    New-Item -ItemType Directory -Path $outputDirectory -Force | Out-Null
    $reportPath=Join-Path $outputDirectory ('cpf-payroll-sep-nov2026-inspection-'+(Get-Date -Format 'yyyyMMdd-HHmmss-fff')+'.json')
    [IO.File]::WriteAllText($reportPath,$jsonText,(New-Object Text.UTF8Encoding($false)))
    Write-Host 'September-November 2026 payroll batches (no changes):'
    $report.batches | Select-Object id,batch_no,sal_month,status,payment_status,historical_import_id,total_employees | Format-Table -AutoSize
    Write-Host 'Source salary amounts; CPF/JCPF include arrears; EPS excluded from JCPF:'
    $summary=foreach($month in 9..11) {
        $rows=@($report.records | Where-Object {$_.year -eq 2026 -and $_.month -eq $month})
        $heads=@($rows | ForEach-Object {$_.salary_heads})
        $stats=@($rows | ForEach-Object {$_.statutory_heads})
        function Sum-Head($items,$property,$numbers) {
            [decimal]$total=0
            foreach($item in $items) {if($null -ne $item -and $item.$property -in $numbers) {$total += [decimal]$item.amount}}
            return $total
        }
        [pscustomobject]@{
            Month=$month;Records=$rows.Count
            CPF=(Sum-Head $heads 'head_count' @(27,29));VPF=(Sum-Head $heads 'head_count' @(28))
            JCPF=(Sum-Head $stats 'stat_head_count' @(3,12))
            LoanPrincipal=(Sum-Head $heads 'head_count' @(30,51));LoanInterest=(Sum-Head $heads 'head_count' @(31))
        }
    }
    $summary | Format-Table -AutoSize
    Write-Host 'Existing passbook entries for these salary months (must reconcile before posting):'
    $report.ledgerEntries | Where-Object {$_.sal_year -eq 2026 -and $_.sal_month -in 9..11} |
        Group-Object sal_month,entry_type | ForEach-Object {
            [pscustomobject]@{MonthAndType=$_.Name;Rows=$_.Count;
                EE=($_.Group | Measure-Object ee_share_credit -Sum).Sum;
                ER=($_.Group | Measure-Object er_share_credit -Sum).Sum;
                VPF=($_.Group | Measure-Object vpf_credit -Sum).Sum;
                Principal=($_.Group | Measure-Object loan_repay_principal -Sum).Sum;
                Interest=($_.Group | Measure-Object loan_repay_interest -Sum).Sum}
        } | Format-Table -AutoSize
    Write-Host ("Snapshot contains {0} loan accounts, {1} legacy recovery rows and {2} batch recovery rows (all dates for these members)." -f
        @($report.loans).Count,@($report.legacyRecoveries).Count,@($report.batchRecoveries).Count)
    Write-Host "READ-ONLY inspection complete. Report: $reportPath"
    Write-Host 'No CPF credits, loan adjustments, salary changes or bank payments were made.'
} finally {
    $env:PGPASSWORD=$previousPassword
    $env:PGCONNECT_TIMEOUT=$previousTimeout
}
