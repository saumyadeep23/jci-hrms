#requires -RunAsAdministrator
[CmdletBinding()]
param()
$ErrorActionPreference = 'Stop'
$oldPassword = $env:PGPASSWORD
try {
    $config = Get-ItemProperty 'HKLM:\SYSTEM\CurrentControlSet\Services\JciHrmsBackend\Parameters'
    $settings = @{}
    foreach ($entry in $config.AppEnvironmentExtra) {
        $parts = $entry -split '=', 2
        if ($parts.Length -eq 2) { $settings[$parts[0]] = $parts[1] }
    }
    foreach ($key in @('SPRING_DATASOURCE_URL','SPRING_DATASOURCE_USERNAME','SPRING_DATASOURCE_PASSWORD')) {
        if (-not $settings[$key]) { throw "Missing service configuration: $key" }
    }
    $dbUri = [uri]($settings['SPRING_DATASOURCE_URL'] -replace '^jdbc:', '')
    if ($dbUri.Host -notin @('localhost','127.0.0.1','::1')) { throw 'Expected local UAT database. No changes made.' }
    $env:PGPASSWORD = $settings['SPRING_DATASOURCE_PASSWORD']
    $psql = 'C:\Program Files\PostgreSQL\18\bin\psql.exe'
    $dbArgs = @('-X','-w','-v','ON_ERROR_STOP=1','-P','pager=off','-h',$dbUri.Host,'-p',"$($dbUri.Port)",'-U',$settings['SPRING_DATASOURCE_USERNAME'],'-d',$dbUri.AbsolutePath.TrimStart('/'))
    $root = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
    $backup = Join-Path $root ('backups/regularizations-five-before-' + (Get-Date -Format 'yyyyMMdd-HHmmss-fff') + '.csv')
    $selection = @'
SELECT r.*, e.employee_code FROM attendance_regularization_applications r
JOIN employees e ON e.id=r.employee_id
WHERE (e.employee_code,r.attendance_date) IN
 (('2822',DATE '2026-11-02'),('2825',DATE '2026-11-02'),('2929',DATE '2026-11-05'),
  ('2937',DATE '2026-11-06'),('2937',DATE '2026-11-13'))
ORDER BY e.employee_code,r.attendance_date,r.id
'@
    & $psql @dbArgs --csv -o $backup -c $selection
    if ($LASTEXITCODE -ne 0) { throw 'Backup failed. No requests removed.' }
    Write-Host "Before-change backup: $backup"
    & $psql @dbArgs -f (Join-Path $PSScriptRoot 'remove-five-regularizations-20261216.sql')
    if ($LASTEXITCODE -ne 0) { throw 'Removal failed and was rolled back. Review database error above.' }
    $verify = "SELECT count(*) FROM attendance_regularization_applications r JOIN employees e ON e.id=r.employee_id WHERE (e.employee_code,r.attendance_date) IN (('2822',DATE '2026-11-02'),('2825',DATE '2026-11-02'),('2929',DATE '2026-11-05'),('2937',DATE '2026-11-06'),('2937',DATE '2026-11-13'))"
    $remaining = & $psql @dbArgs -At -c $verify
    if ($LASTEXITCODE -ne 0 -or [int]($remaining -join '') -ne 0) { throw 'Removal committed but verification failed. Inspect before continuing.' }
    Write-Host 'Verified: no selected regularisation requests remain. Original records preserved in attendance audit.'
    Write-Host 'Now select November 2026 in Payroll Attendance Period and click Re-evaluate and check.'
    Write-Host 'Attendance will be derived from existing evidence. Missing attendance may resolve as unpaid absence.'
} finally {
    $env:PGPASSWORD = $oldPassword
}
