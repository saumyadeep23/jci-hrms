#requires -RunAsAdministrator
[CmdletBinding()]
param([string]$DatabaseAdmin = 'postgres', [string]$EnvFile = 'E:/UAT Configuration/hrms-backend.env')
$ErrorActionPreference = 'Stop'
$root = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
$pgBin = 'C:/Program Files/PostgreSQL/18/bin'
$java = 'C:/Program Files/Java/jdk-21.0.12.1/bin/java.exe'
$migration = Join-Path $root 'backend/src/main/resources/db/migration/V290_2__cpf_recovery_commencement.sql'
$runner = Join-Path $PSScriptRoot 'RunHrmsMigration.java'
$settings = Get-ItemProperty 'HKLM:/SYSTEM/CurrentControlSet/Services/JciHrmsBackend/Parameters'
$match = [regex]::Match($settings.AppParameters, '(?i)(?:^|\s)-jar\s+(?:"([^"]+)"|(\S+))')
if (-not $match.Success) { throw 'Cannot identify the configured backend JAR.' }
$jar = if ($match.Groups[1].Success) { $match.Groups[1].Value } else { $match.Groups[2].Value }
if (-not [IO.Path]::IsPathRooted($jar)) { $jar = Join-Path $settings.AppDirectory $jar }
$config = @{}
function Read-Settings($lines) {
    foreach ($line in $lines) { if ($line -match '^\s*([^#=\s]+)=(.*)$') { $config[$Matches[1]] = $Matches[2] } }
}
if (Test-Path -LiteralPath $EnvFile) { Read-Settings (Get-Content -LiteralPath $EnvFile) }
foreach ($line in @($settings.AppEnvironmentExtra)) {
    if ($line -like '@*') { Read-Settings (Get-Content -LiteralPath $line.Substring(1)) }
    else { Read-Settings @($line) }
}
if (-not $config['SPRING_DATASOURCE_URL']) { throw 'Configured database URL is unavailable.' }
$uri = [Uri]($config['SPRING_DATASOURCE_URL'] -replace '^jdbc:', '')
if ($uri.Host -notin @('localhost', '127.0.0.1', '::1')) { throw 'Expected the local UAT database.' }
$port = if ($uri.Port -gt 0) { $uri.Port } else { 5432 }
$pgArgs = @('-h', $uri.Host, '-p', "$port", '-U', $DatabaseAdmin, '-d', $uri.AbsolutePath.TrimStart('/'), '-w')
$work = Join-Path $root ('backups/cpf-backlog-recovery-' + (Get-Date -Format 'yyyyMMdd-HHmmss'))
$lib = Join-Path $work 'lib'
$sql = Join-Path $work 'sql'
New-Item -ItemType Directory -Path $work, $lib, $sql -Force | Out-Null
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem
$archive = [IO.Compression.ZipFile]::OpenRead($jar)
try {
    foreach ($entry in $archive.Entries) {
        $destination = $null
        if ($entry.FullName -like 'BOOT-INF/lib/*.jar') { $destination = Join-Path $lib $entry.Name }
        elseif ($entry.FullName -like 'BOOT-INF/classes/db/migration/*.sql') { $destination = Join-Path $sql $entry.Name }
        if ($destination) { [IO.Compression.ZipFileExtensions]::ExtractToFile($entry, $destination, $true) }
    }
} finally { $archive.Dispose() }
# Use the deployed migrations plus the isolated V290.2 patch only.
Copy-Item -LiteralPath $migration -Destination $sql -Force
$password = Read-Host "Database password for $DatabaseAdmin" -AsSecureString
$credential = New-Object System.Management.Automation.PSCredential($DatabaseAdmin, $password)
$oldPgPassword = $env:PGPASSWORD
$oldMigrationPassword = $env:HRMS_MIGRATION_PASSWORD
try {
    $env:PGPASSWORD = $credential.GetNetworkCredential().Password
    $before = & (Join-Path $pgBin 'psql.exe') @pgArgs -X -At -v ON_ERROR_STOP=1 -c 'SELECT version FROM flyway_schema_history WHERE success AND version IS NOT NULL ORDER BY installed_rank DESC LIMIT 1;'
    if ($LASTEXITCODE -ne 0 -or "$before".Trim() -notin @('290.1','290.2')) { throw "Expected schema V290.1 or V290.2; detected schema $before. No changes performed." }
    & (Join-Path $pgBin 'pg_dump.exe') @pgArgs -Fc -f (Join-Path $work 'database-before.dump')
    if ($LASTEXITCODE -ne 0) { throw 'Database backup failed. No migration performed.' }
    $env:HRMS_MIGRATION_PASSWORD = $credential.GetNetworkCredential().Password
    & $java -cp (Join-Path $lib '*') $runner $config['SPRING_DATASOURCE_URL'] $DatabaseAdmin $sql 290.2
    if ($LASTEXITCODE -ne 0) { throw 'Flyway V290.2 failed.' }
    & (Join-Path $pgBin 'psql.exe') @pgArgs -X -v ON_ERROR_STOP=1 -c "SELECT table_name, column_name, data_type FROM information_schema.columns WHERE table_schema = 'public' AND table_name IN ('cpf_application','cpf_loan_applications') AND column_name = 'recovery_start_date';"
    if ($LASTEXITCODE -ne 0) { throw 'Master verification failed.' }
    Write-Host "SUCCESS: CPF recovery commencement persisted. Backup: $work. No application restart or claim changes performed."
} finally {
    $env:PGPASSWORD = $oldPgPassword
    $env:HRMS_MIGRATION_PASSWORD = $oldMigrationPassword
    $credential = $null
    $password.Dispose()
}
