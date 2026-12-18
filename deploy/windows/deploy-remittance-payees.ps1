#requires -RunAsAdministrator
[CmdletBinding()]
param(
    [string]$HealthUri = 'http://127.0.0.1:8080/actuator/health',
    [string]$FrontendUri = 'http://127.0.0.1:8090',
    [string]$EnvFile = 'E:/UAT Configuration/hrms-backend.env',
    [string]$BackupDbUser = 'postgres'
)
$ErrorActionPreference = 'Stop'
if (-not $BackupDbUser) { throw 'A database backup/migration account is required (normally postgres).' }
$projectRoot = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
$payloadRoot = Join-Path $projectRoot 'backend/releases/remittance-payees-20261203'
$frontendSource = Join-Path $projectRoot 'frontend/releases/remittance-payees-20261203'
$frontendTarget = Join-Path $projectRoot 'frontend/dist'
if (-not (Test-Path -LiteralPath (Join-Path $payloadRoot 'frontend-manifest.json'))) { throw 'Frontend release is not built. Run deploy/windows/build-remittance-payees-offline.ps1 as Administrator first.' }
$serviceName = 'JciHrmsBackend'
$pgBin = 'C:/Program Files/PostgreSQL/18/bin'
$javaExe = 'C:/Program Files/Java/jdk-21.0.12.1/bin/java.exe'
$migrationRunner = Join-Path $PSScriptRoot 'RunHrmsMigration.java'
if (-not (Test-Path -LiteralPath $javaExe)) { throw 'Required JDK 21 executable is missing.' }
if (-not (Test-Path -LiteralPath $migrationRunner)) { throw 'Deployment migration runner is missing.' }
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem
$manifest = Get-Content -LiteralPath (Join-Path $payloadRoot 'manifest.json') -Raw | ConvertFrom-Json
foreach ($item in $manifest) {
    $file = Join-Path $payloadRoot $item.path
    if ((Get-FileHash -LiteralPath $file -Algorithm SHA256).Hash -ne $item.sha256) { throw "Payload checksum mismatch: $($item.path)" }
}
$frontendManifest = Get-Content -LiteralPath (Join-Path $payloadRoot 'frontend-manifest.json') -Raw | ConvertFrom-Json
foreach ($item in $frontendManifest) {
    $file = Join-Path $frontendSource $item.path
    if ((Get-FileHash -LiteralPath $file -Algorithm SHA256).Hash -ne $item.sha256) { throw "Frontend checksum mismatch: $($item.path)" }
}
$settings = Get-ItemProperty "HKLM:/SYSTEM/CurrentControlSet/Services/$serviceName/Parameters"
$jarMatch = [regex]::Match($settings.AppParameters, '(?i)(?:^|\s)-jar\s+(?:"([^"]+)"|(\S+))')
if (-not $jarMatch.Success) { throw 'Cannot identify configured backend JAR.' }
$jarArgument = if ($jarMatch.Groups[1].Success) { $jarMatch.Groups[1].Value } else { $jarMatch.Groups[2].Value }
$liveJar = if ([IO.Path]::IsPathRooted($jarArgument)) { $jarArgument } else { Join-Path $settings.AppDirectory $jarArgument }
$liveJar = [IO.Path]::GetFullPath($liveJar)
$allowedBackend = [IO.Path]::GetFullPath((Join-Path $projectRoot 'backend')) + [IO.Path]::DirectorySeparatorChar
if (-not $liveJar.StartsWith($allowedBackend, [StringComparison]::OrdinalIgnoreCase)) { throw "Unexpected backend path: $liveJar" }
$builtIndex = Get-Content -LiteralPath (Join-Path $frontendSource 'index.html') -Raw
$oldIndex = Get-Content -LiteralPath (Join-Path $frontendTarget 'index.html') -Raw
$servedIndex = (Invoke-WebRequest -Uri $FrontendUri -UseBasicParsing -TimeoutSec 10).Content
$oldAsset = [regex]::Match($oldIndex, '/assets/index-[^" ]+\.js').Value
if (-not $oldAsset -or -not $servedIndex.Contains($oldAsset)) { throw 'Served frontend does not match frontend/dist; no deployment performed.' }
$newAsset = [regex]::Match($builtIndex, '/assets/index-[^" ]+\.js').Value
if (-not $newAsset) { throw 'Built frontend entry point is missing.' }
# Read credentials without writing or printing them. Explicit service settings take priority.
$environmentMap = @{}
function Add-EnvironmentLines($lines) {
    foreach ($line in $lines) {
        if ($line -match '^\s*([^#=\s]+)=(.*)$') { $environmentMap[$Matches[1]] = $Matches[2] }
    }
}
if (Test-Path -LiteralPath $EnvFile) { Add-EnvironmentLines (Get-Content -LiteralPath $EnvFile) }
foreach ($line in @($settings.AppEnvironmentExtra)) {
    if ($line -like '@*') { Add-EnvironmentLines (Get-Content -LiteralPath $line.Substring(1)) }
    else { Add-EnvironmentLines @($line) }
}
foreach ($key in @('SPRING_DATASOURCE_URL','SPRING_DATASOURCE_USERNAME','SPRING_DATASOURCE_PASSWORD')) {
    if (-not $environmentMap.ContainsKey($key)) { throw "Missing $key in service settings or EnvFile; no deployment performed." }
}
$databaseUri = [Uri]($environmentMap['SPRING_DATASOURCE_URL'] -replace '^jdbc:', '')
if ($databaseUri.Host -notin @('localhost','127.0.0.1','::1')) { throw 'Expected a local UAT database.' }
$databaseName = $databaseUri.AbsolutePath.TrimStart('/')
$databasePort = if ($databaseUri.Port -gt 0) { $databaseUri.Port } else { 5432 }
$pgArgs = @('-h', $databaseUri.Host, '-p', "$databasePort", '-U', $environmentMap['SPRING_DATASOURCE_USERNAME'], '-d', $databaseName, '-w')
$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$backupDir = Join-Path $projectRoot "backups/travel-claims-$stamp"
New-Item -ItemType Directory -Path $backupDir | Out-Null
$backupJar = Join-Path $backupDir 'backend-original.jar'
$stagedJar = Join-Path $backupDir 'backend-patched.jar'
$backupFrontend = Join-Path $backupDir 'frontend'
$originalJarHash = (Get-FileHash -LiteralPath $liveJar -Algorithm SHA256).Hash
Copy-Item -LiteralPath $liveJar -Destination $backupJar
Copy-Item -LiteralPath $liveJar -Destination $stagedJar
Copy-Item -LiteralPath $frontendTarget -Destination $backupFrontend -Recurse
$archive = [IO.Compression.ZipFile]::Open($stagedJar, [IO.Compression.ZipArchiveMode]::Update)
try {
    foreach ($item in $manifest) {
        $entryName = 'BOOT-INF/classes/' + $item.path
        $entry = $archive.GetEntry($entryName)
        if ($null -ne $entry) { $entry.Delete() }

        [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($archive, (Join-Path $payloadRoot $item.path), $entryName) | Out-Null
    }
} finally { $archive.Dispose() }
# Use the actual deployed migration history and Flyway libraries, plus migrations through V291.
$migrationRuntime = Join-Path $backupDir 'migration-runtime'
$migrationLibraries = Join-Path $migrationRuntime 'lib'
$migrationScripts = Join-Path $migrationRuntime 'sql'
New-Item -ItemType Directory -Path $migrationLibraries, $migrationScripts | Out-Null
$archive = [IO.Compression.ZipFile]::OpenRead($stagedJar)
try {
    foreach ($entry in $archive.Entries) {
        $destination = $null
        if ($entry.FullName -like 'BOOT-INF/lib/*.jar') { $destination = Join-Path $migrationLibraries $entry.Name }
        elseif ($entry.FullName -like 'BOOT-INF/classes/db/migration/*.sql') { $destination = Join-Path $migrationScripts $entry.Name }
        if ($destination) { [IO.Compression.ZipFileExtensions]::ExtractToFile($entry, $destination, $true) }
    }
} finally { $archive.Dispose() }
$oldPassword = $env:PGPASSWORD
$oldMigrationPassword = $env:HRMS_MIGRATION_PASSWORD
$stopped = $false
$frontendPublished = $false
try {
    $env:PGPASSWORD = $environmentMap['SPRING_DATASOURCE_PASSWORD']
    $before = & (Join-Path $pgBin 'psql.exe') @pgArgs -At -v ON_ERROR_STOP=1 -c 'SELECT version FROM flyway_schema_history WHERE success AND version IS NOT NULL ORDER BY installed_rank DESC LIMIT 1;'
    if ($LASTEXITCODE -ne 0 -or "$before".Trim() -notin @('287','288','289','290','291')) { throw 'Expected database schema version 287 through 291; no service changes performed.' }
    $dumpLog = Join-Path $backupDir 'database-backup-error.log'
    $backupPgArgs = $pgArgs
    if ($BackupDbUser) {
        $backupPassword = Read-Host "Database password for backup account $BackupDbUser" -AsSecureString
        $backupCredential = New-Object System.Management.Automation.PSCredential($BackupDbUser, $backupPassword)
        $env:PGPASSWORD = $backupCredential.GetNetworkCredential().Password
        $backupPgArgs = @('-h', $databaseUri.Host, '-p', "$databasePort", '-U', $BackupDbUser, '-d', $databaseName, '-w')
    }
    $previousErrorPreference = $ErrorActionPreference
    try {
        # Windows PowerShell treats native stderr as ErrorRecord objects. Capture diagnostics
        # without allowing that behavior to obscure pg_dump's exit status and actual error.
        $ErrorActionPreference = 'Continue'
        & (Join-Path $pgBin 'pg_dump.exe') @backupPgArgs -Fc -f (Join-Path $backupDir 'database-before.dump') 2> $dumpLog
        $dumpExitCode = $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $previousErrorPreference
        $env:PGPASSWORD = $environmentMap['SPRING_DATASOURCE_PASSWORD']
    }
    if ($dumpExitCode -ne 0) {
        $dumpDetails = (Get-Content -LiteralPath $dumpLog -TotalCount 12) -join [Environment]::NewLine
        throw "Database backup failed (exit $dumpExitCode); no service changes performed. Diagnostic log: $dumpLog$([Environment]::NewLine)$dumpDetails"
    }
    if ((Get-FileHash -LiteralPath $liveJar -Algorithm SHA256).Hash -ne $originalJarHash) { throw 'Active JAR changed while preparing deployment.' }
    Write-Host "Backup complete: $backupDir. Applying pending migrations through V291 with a separate migration account."
    Stop-Service -Name $serviceName
    $stopped = $true
    (Get-Service $serviceName).WaitForStatus('Stopped', [TimeSpan]::FromSeconds(45))
    try {
        $migrationUser = $environmentMap['SPRING_DATASOURCE_USERNAME']
        $env:HRMS_MIGRATION_PASSWORD = $environmentMap['SPRING_DATASOURCE_PASSWORD']
        if ($BackupDbUser) {
            $migrationUser = $BackupDbUser
            $env:HRMS_MIGRATION_PASSWORD = $backupCredential.GetNetworkCredential().Password
        }
        & $javaExe -cp (Join-Path $migrationLibraries '*') $migrationRunner $environmentMap['SPRING_DATASOURCE_URL'] $migrationUser $migrationScripts 291
        if ($LASTEXITCODE -ne 0) { throw 'Dedicated Flyway migration failed; application deployment stopped.' }
    } finally { $env:HRMS_MIGRATION_PASSWORD = $oldMigrationPassword }
    # Ensure the restricted application account can read the master created by the migration account.
    if ($environmentMap['SPRING_DATASOURCE_USERNAME'] -notmatch '^[A-Za-z_][A-Za-z0-9_]*$') { throw 'Unexpected application database role name.' }
    $grantSql = 'GRANT SELECT ON TABLE public.travel_class_master TO "' + $environmentMap['SPRING_DATASOURCE_USERNAME'] + '";'
    $env:PGPASSWORD = $backupCredential.GetNetworkCredential().Password
    $grantSql += ' GRANT SELECT, INSERT ON TABLE public.claim_payee_documents, public.claim_payee_actions TO "' + $environmentMap['SPRING_DATASOURCE_USERNAME'] + '";'
    $grantSql += ' GRANT USAGE, SELECT ON SEQUENCE public.claim_payee_documents_id_seq, public.claim_payee_actions_id_seq TO "' + $environmentMap['SPRING_DATASOURCE_USERNAME'] + '";'
    & (Join-Path $pgBin 'psql.exe') @backupPgArgs -v ON_ERROR_STOP=1 -c $grantSql
    if ($LASTEXITCODE -ne 0) { throw 'Application master-table read permission could not be granted.' }
    $env:PGPASSWORD = $environmentMap['SPRING_DATASOURCE_PASSWORD']
    Copy-Item -LiteralPath $stagedJar -Destination $liveJar -Force
    Start-Service -Name $serviceName
    $healthy = $false
    for ($attempt = 0; $attempt -lt 60; $attempt++) {
        Start-Sleep -Seconds 3
        try { if ((Invoke-RestMethod -Uri $HealthUri -TimeoutSec 3).status -eq 'UP') { $healthy = $true; break } } catch { }
    }
    if (-not $healthy) { throw 'Backend did not become healthy after deployment.' }
    $applied = & (Join-Path $pgBin 'psql.exe') @pgArgs -At -v ON_ERROR_STOP=1 -c "SELECT count(*) FROM flyway_schema_history WHERE version IN ('288','289','290','291') AND success;"
    if ($LASTEXITCODE -ne 0 -or "$applied".Trim() -ne '4') { throw 'Flyway migrations V288-V291 were not successfully recorded.' }
    $frontendPublished = $true
    Get-ChildItem -LiteralPath $frontendSource -Force | Where-Object { $_.Name -ne 'index.html' } | ForEach-Object { Copy-Item -LiteralPath $_.FullName -Destination $frontendTarget -Recurse -Force }
    Copy-Item -LiteralPath (Join-Path $frontendSource 'index.html') -Destination (Join-Path $frontendTarget 'index.html') -Force
    # Keep existing hashed assets so open browser tabs can finish their current session.
    $publishedIndex = (Invoke-WebRequest -Uri $FrontendUri -UseBasicParsing -TimeoutSec 10).Content
    if (-not $publishedIndex.Contains($newAsset)) { throw 'Frontend deployment verification failed.' }
    $assetResponse = Invoke-WebRequest -Uri ($FrontendUri.TrimEnd('/') + $newAsset) -UseBasicParsing -TimeoutSec 10
    if ($assetResponse.StatusCode -ne 200) { throw 'Frontend entry asset is unavailable.' }
    Write-Host 'SUCCESS: database through V291 applied, backend UP, frontend deployed. Refresh Travel Claims.'
} catch {
    $failure = $_
    if ($frontendPublished) { Get-ChildItem -LiteralPath $backupFrontend -Force | ForEach-Object { Copy-Item -LiteralPath $_.FullName -Destination $frontendTarget -Recurse -Force } }
    if ($stopped) {
        Stop-Service -Name $serviceName -ErrorAction SilentlyContinue
        (Get-Service $serviceName).WaitForStatus('Stopped', [TimeSpan]::FromSeconds(45))
        Copy-Item -LiteralPath $backupJar -Destination $liveJar -Force
        Start-Service -Name $serviceName
        Write-Warning 'Original application restored. Successful additive migrations through V291 are retained; database backup is available.'
    }
    throw $failure
} finally {
    $env:PGPASSWORD = $oldPassword
    $env:HRMS_MIGRATION_PASSWORD = $oldMigrationPassword
    $backupCredential = $null
    if ($null -ne $backupPassword) { $backupPassword.Dispose(); $backupPassword = $null }
}







