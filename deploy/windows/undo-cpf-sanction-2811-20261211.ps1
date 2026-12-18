#requires -RunAsAdministrator
[CmdletBinding()]
param([string]$DatabaseAdmin = 'postgres', [string]$EnvFile = 'E:/UAT Configuration/hrms-backend.env')
$ErrorActionPreference = 'Stop'
$root = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
$psql = 'C:/Program Files/PostgreSQL/18/bin/psql.exe'
$config = @{}
function Read-Settings($lines) {
    foreach ($line in $lines) { if ($line -match '^\s*([^#=\s]+)=(.*)$') { $config[$Matches[1]] = $Matches[2] } }
}
if (Test-Path -LiteralPath $EnvFile) { Read-Settings (Get-Content -LiteralPath $EnvFile) }
$settings = Get-ItemProperty 'HKLM:/SYSTEM/CurrentControlSet/Services/JciHrmsBackend/Parameters'
foreach ($line in @($settings.AppEnvironmentExtra)) {
    if ($line -like '@*') { Read-Settings (Get-Content -LiteralPath $line.Substring(1)) }
    else { Read-Settings @($line) }
}
if (-not $config['SPRING_DATASOURCE_URL']) { throw 'Configured database URL is unavailable; no changes made.' }
$uri = [Uri]($config['SPRING_DATASOURCE_URL'] -replace '^jdbc:', '')
if ($uri.Host -notin @('localhost', '127.0.0.1', '::1')) { throw 'Expected local UAT database; no changes made.' }
$port = if ($uri.Port -gt 0) { $uri.Port } else { 5432 }
$pgArgs = @('-X','-w','-v','ON_ERROR_STOP=1','-P','pager=off','-h',$uri.Host,'-p',"$port",'-U',$DatabaseAdmin,'-d',$uri.AbsolutePath.TrimStart('/'))
$backup = Join-Path $root ('backups/cpf-sanction-undo-2811-' + (Get-Date -Format 'yyyyMMdd-HHmmss-fff'))
New-Item -ItemType Directory -Path $backup | Out-Null
$password = Read-Host "Database password for $DatabaseAdmin" -AsSecureString
$credential = New-Object System.Management.Automation.PSCredential($DatabaseAdmin, $password)
$oldPassword = $env:PGPASSWORD
try {
    $env:PGPASSWORD = $credential.GetNetworkCredential().Password
    $snapshot = Join-Path $backup 'before.json'
    $query = "SELECT jsonb_build_object('application', to_jsonb(a), 'headAllocations', COALESCE((SELECT jsonb_agg(to_jsonb(h)) FROM cpf_application_ledger_allocation h WHERE h.application_id = a.id), '[]'::jsonb)) FROM cpf_application a WHERE a.application_number = 'CPFA/2026-2027/0001' AND a.employee_code = '2811';"
    & $psql @pgArgs -At -o $snapshot -c $query
    if ($LASTEXITCODE -ne 0) { throw 'Before-change snapshot failed; no changes made.' }
    $before = Get-Content -LiteralPath $snapshot -Raw | ConvertFrom-Json
    if (-not $before.application.id) { throw 'Confirmed application not found; no changes made.' }
    Write-Host "Application: $($before.application.application_number); Employee: $($before.application.employee_code); Status: $($before.application.status)"
    & $psql @pgArgs -f (Join-Path $PSScriptRoot 'undo-cpf-sanction-2811-20261211.sql')
    if ($LASTEXITCODE -ne 0) { throw 'Sanction undo stopped; transaction rolled back. Review the database error above.' }
    Write-Host "SUCCESS: CPFA/2026-2027/0001 restored to APPLIED (or already APPLIED). Original sanction retained in audit_logs. Backup: $backup"
    Write-Host 'Refresh Loan & Withdrawal Applications. The original application and supporting documents are retained. No backend restart required.'
} finally {
    $env:PGPASSWORD = $oldPassword
    $credential = $null
    $password.Dispose()
}
