#requires -RunAsAdministrator
[CmdletBinding()]
param(
    [string]$HealthUri='http://127.0.0.1:8080/actuator/health',
    [string]$FrontendUri='http://127.0.0.1:8090',
    [string]$EnvFile='E:/UAT Configuration/hrms-backend.env',
    [string]$DatabaseAdmin='postgres'
)
$ErrorActionPreference='Stop'
$root=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
$payload=Join-Path $root 'backend/releases/tour-approval-20261211'
$release=Join-Path $root 'frontend/releases/tour-approval-20261211'
$target=Join-Path $root 'frontend/dist'
$service='JciHrmsBackend'
$pgBin='C:/Program Files/PostgreSQL/18/bin'
$java='C:/Program Files/Java/jdk-21.0.12.1/bin/java.exe'
$runner=Join-Path $PSScriptRoot 'RunTourMigration.java'
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem
function Verify-Manifest($directory,$manifestPath) {
    $entries=Get-Content -LiteralPath $manifestPath -Raw | ConvertFrom-Json
    if($entries.Count -eq 0){throw "Empty manifest: $manifestPath"}
    $allowed=[IO.Path]::GetFullPath($directory)+[IO.Path]::DirectorySeparatorChar
    foreach($entry in $entries) {
        $file=[IO.Path]::GetFullPath((Join-Path $directory $entry.path))
        if(-not $file.StartsWith($allowed,[StringComparison]::OrdinalIgnoreCase)){throw 'Manifest path outside release.'}
        if((Get-FileHash -LiteralPath $file -Algorithm SHA256).Hash -ne $entry.sha256){throw "Checksum mismatch: $($entry.path)"}
    }
}
function Fetch-Local([string]$Uri) {
    $request=[Net.HttpWebRequest]::Create($Uri)
    $request.Proxy=$null; $request.KeepAlive=$false; $request.Timeout=5000
    $response=$null; $reader=$null
    try { $response=$request.GetResponse(); $reader=New-Object IO.StreamReader($response.GetResponseStream()); return $reader.ReadToEnd() }
    finally {if($reader){$reader.Dispose()}; if($response){$response.Close()}}
}
function Wait-Healthy {
    for($i=0;$i -lt 40;$i++) {
        try {if((Fetch-Local $HealthUri | ConvertFrom-Json).status -eq 'UP'){return}} catch {}
        Start-Sleep -Seconds 3
    }
    throw 'Backend did not become healthy.'
}
function Patch-Jar($jar,$entries) {
    $archive=[IO.Compression.ZipFile]::Open($jar,[IO.Compression.ZipArchiveMode]::Update)
    try {
        foreach($entry in $entries) {
            $name='BOOT-INF/classes/'+$entry.path
            $old=$archive.GetEntry($name); if($old){$old.Delete()}
            [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($archive,(Join-Path $payload $entry.path),$name) | Out-Null
        }
    } finally {$archive.Dispose()}
}
Verify-Manifest $payload (Join-Path $payload 'manifest.json')
Verify-Manifest $release (Join-Path $payload 'frontend-manifest.json')
Verify-Manifest $root (Join-Path $payload 'deployment-tools-manifest.json')
if((Get-Service $service).Status -ne 'Running'){throw 'Expected running UAT backend; no changes performed.'}
if((Fetch-Local $HealthUri | ConvertFrom-Json).status -ne 'UP'){throw 'Backend is not healthy; no changes performed.'}
$settings=Get-ItemProperty "HKLM:/SYSTEM/CurrentControlSet/Services/$service/Parameters"
$match=[regex]::Match($settings.AppParameters,'(?i)(?:^|\s)-jar\s+(?:"([^"]+)"|(\S+))')
if(-not $match.Success){throw 'Cannot identify the configured backend JAR.'}
$argument=if($match.Groups[1].Success){$match.Groups[1].Value}else{$match.Groups[2].Value}
$liveJar=if([IO.Path]::IsPathRooted($argument)){$argument}else{Join-Path $settings.AppDirectory $argument}
$liveJar=[IO.Path]::GetFullPath($liveJar)
if(-not $liveJar.StartsWith((Join-Path $root 'backend')+[IO.Path]::DirectorySeparatorChar,[StringComparison]::OrdinalIgnoreCase)){throw 'Backend path is outside project.'}
$oldAsset=[regex]::Match((Get-Content -LiteralPath (Join-Path $target 'index.html') -Raw),'/assets/index-[^" ]+\.js').Value
$newAsset=[regex]::Match((Get-Content -LiteralPath (Join-Path $release 'index.html') -Raw),'/assets/index-[^" ]+\.js').Value
if(-not $oldAsset -or -not $newAsset -or -not (Fetch-Local $FrontendUri).Contains($oldAsset)){throw 'Served frontend does not match frontend/dist.'}
# Credentials remain in memory and are never written to deployment logs.
$config=@{}
function Read-Settings($lines) {foreach($line in $lines){if($line -match '^\s*([^#=\s]+)=(.*)$'){$config[$Matches[1]]=$Matches[2]}}}
if(Test-Path -LiteralPath $EnvFile){Read-Settings (Get-Content -LiteralPath $EnvFile)}
foreach($line in @($settings.AppEnvironmentExtra)){
    if($line -like '@*'){Read-Settings (Get-Content -LiteralPath $line.Substring(1))}else{Read-Settings @($line)}
}
if(-not $config['SPRING_DATASOURCE_URL'] -or -not $config['SPRING_DATASOURCE_USERNAME']){throw 'Database configuration is unavailable.'}
$uri=[Uri]($config['SPRING_DATASOURCE_URL'] -replace '^jdbc:','')
if($uri.Host -notin @('localhost','127.0.0.1','::1')){throw 'Expected local UAT database.'}
$appRole=$config['SPRING_DATASOURCE_USERNAME']
if($appRole -notmatch '^[A-Za-z_][A-Za-z0-9_]*$'){throw 'Unexpected application database role.'}
$port=if($uri.Port -gt 0){$uri.Port}else{5432}
$pgArgs=@('-h',$uri.Host,'-p',"$port",'-U',$DatabaseAdmin,'-d',$uri.AbsolutePath.TrimStart('/'),'-w')
$backup=Join-Path $root ('backups/tour-approval-'+(Get-Date -Format 'yyyyMMdd-HHmmss-fff'))
$lib=Join-Path $backup 'lib'; $sql=Join-Path $backup 'sql'
New-Item -ItemType Directory -Path $backup,$lib,$sql | Out-Null
$original=Join-Path $backup 'backend-original.jar'; $staged=Join-Path $backup 'backend-patched.jar'
$rollback=Join-Path $backup 'backend-rollback-compatible.jar'
$originalHash=(Get-FileHash -LiteralPath $liveJar -Algorithm SHA256).Hash
Copy-Item -LiteralPath $liveJar -Destination $original
Copy-Item -LiteralPath $liveJar -Destination $staged
Copy-Item -LiteralPath $target -Destination (Join-Path $backup 'frontend') -Recurse
$manifest=Get-Content -LiteralPath (Join-Path $payload 'manifest.json') -Raw | ConvertFrom-Json
Patch-Jar $staged $manifest
# Match against the actual active release, not a full rebuild of unrelated local changes.
$archive=[IO.Compression.ZipFile]::OpenRead($staged)
try {
    $prerequisites=@{
        'service/LeaveSanctionAuthorityResolver'=@('resolve','sanctionAuthority')
        'service/TravelClaimAboveCeilingService'=@('requireCurrentAccommodationCalculation','requireCurrentRoadCalculation')
        'repository/EmployeeRepository'=@('findForWorkflowUpdate')
    }
    foreach($required in $prerequisites.Keys){
        $entry=$archive.GetEntry("BOOT-INF/classes/in/gov/jci/hrms/$required.class")
        if(-not $entry){throw "Active backend lacks prerequisite $required"}
        $stream=$entry.Open(); $memory=New-Object IO.MemoryStream
        try {$stream.CopyTo($memory); $symbols=[Text.Encoding]::ASCII.GetString($memory.ToArray())}
        finally {$stream.Dispose();$memory.Dispose()}
        foreach($symbol in $prerequisites[$required]){if(-not $symbols.Contains($symbol)){throw "Active backend lacks prerequisite $required.$symbol; deploy prerequisite release first."}}
    }
    foreach($entry in $archive.Entries){
        $destination=$null
        if($entry.FullName -like 'BOOT-INF/lib/*.jar'){$destination=Join-Path $lib $entry.Name}
        elseif($entry.FullName -like 'BOOT-INF/classes/db/migration/*.sql'){$destination=Join-Path $sql $entry.Name}
        if($destination){[IO.Compression.ZipFileExtensions]::ExtractToFile($entry,$destination,$true)}
    }
} finally {$archive.Dispose()}
Copy-Item -LiteralPath $original -Destination $rollback
Patch-Jar $rollback @($manifest | Where-Object {$_.path -eq 'db/migration/V293__tour_approval_workflow.sql' -or $_.path -eq 'in/gov/jci/hrms/entity/TourRequestStatus.class'})
$oldPg=$env:PGPASSWORD; $oldMigration=$env:HRMS_MIGRATION_PASSWORD
$password=$null; $credential=$null; $stopped=$false; $healthy=$false; $frontTouched=$false; $migrated=$false
try {
    $password=Read-Host "Database password for $DatabaseAdmin" -AsSecureString
    $credential=New-Object Management.Automation.PSCredential($DatabaseAdmin,$password)
    $env:PGPASSWORD=$credential.GetNetworkCredential().Password
    $env:HRMS_MIGRATION_PASSWORD=$env:PGPASSWORD
    $before=& (Join-Path $pgBin 'psql.exe') @pgArgs -X -At -v ON_ERROR_STOP=1 -c 'SELECT version FROM flyway_schema_history WHERE success AND version IS NOT NULL ORDER BY installed_rank DESC LIMIT 1;'
    if($LASTEXITCODE -ne 0){throw 'Cannot read Flyway history.'}
    if("$before".Trim() -notmatch '^(290(?:\.[0-9]+)*|291|292|293)$'){throw "Unsupported current schema V$before; no live changes performed."}
    & $java -cp (Join-Path $lib '*') $runner $config['SPRING_DATASOURCE_URL'] $DatabaseAdmin $sql validate
    if($LASTEXITCODE -ne 0){throw 'Migration preflight failed; no live changes performed.'}
    $dump=Join-Path $backup 'database-before.dump'
    & (Join-Path $pgBin 'pg_dump.exe') @pgArgs -Fc -f $dump
    if($LASTEXITCODE -ne 0 -or -not (Test-Path -LiteralPath $dump) -or (Get-Item -LiteralPath $dump).Length -eq 0){throw 'Database backup failed; no live changes performed.'}
    & (Join-Path $pgBin 'pg_restore.exe') --list $dump | Out-Null
    if($LASTEXITCODE -ne 0){throw 'Database backup archive is unreadable; no live changes performed.'}
    if((Get-FileHash -LiteralPath $liveJar -Algorithm SHA256).Hash -ne $originalHash){throw 'Active backend changed during preparation.'}
    Write-Host "Backup verified: $backup. Applying tour migration V293."
    $stopped=$true
    Stop-Service $service
    (Get-Service $service).WaitForStatus('Stopped',[TimeSpan]::FromSeconds(45))
    & $java -cp (Join-Path $lib '*') $runner $config['SPRING_DATASOURCE_URL'] $DatabaseAdmin $sql migrate
    if($LASTEXITCODE -ne 0){throw 'Tour migration failed.'}
    $migrated=$true
    & (Join-Path $pgBin 'psql.exe') @pgArgs -X -v ON_ERROR_STOP=1 -c ('GRANT USAGE, SELECT ON SEQUENCE public.tour_request_ref_seq TO "'+$appRole+'";')
    if($LASTEXITCODE -ne 0){throw 'Tour reference sequence permission grant failed.'}
    $verified=& (Join-Path $pgBin 'psql.exe') @pgArgs -X -At -v ON_ERROR_STOP=1 -c "SELECT count(*) FROM flyway_schema_history WHERE version='293' AND script='V293__tour_approval_workflow.sql' AND success;"
    if($LASTEXITCODE -ne 0 -or "$verified".Trim() -ne '1'){throw 'Tour migration record was not verified.'}
    Copy-Item -LiteralPath $staged -Destination $liveJar -Force
    Start-Service $service
    Wait-Healthy
    $healthy=$true
    $frontTouched=$true
    Get-ChildItem -LiteralPath $release -Force | Where-Object Name -ne 'index.html' | ForEach-Object {Copy-Item -LiteralPath $_.FullName -Destination $target -Recurse -Force}
    Copy-Item -LiteralPath (Join-Path $release 'index.html') -Destination (Join-Path $target 'index.html') -Force
    if(-not (Fetch-Local $FrontendUri).Contains($newAsset)){throw 'Published frontend verification failed.'}
    [void](Fetch-Local ($FrontendUri.TrimEnd('/')+$newAsset))
    [void](Fetch-Local ($FrontendUri.TrimEnd('/')+'/tours'))
    [void](Fetch-Local ($FrontendUri.TrimEnd('/')+'/tour-approvals'))
    Write-Host "SUCCESS: Tour approval V293 applied; backend UP; frontend published. Backup: $backup"
    Write-Host 'Refresh HRMS. Leave Management > Apply & My Tours / Tour Approval / Forwarding.'
} catch {
    $failure=$_
    if($frontTouched){Get-ChildItem -LiteralPath (Join-Path $backup 'frontend') -Force | ForEach-Object {Copy-Item -LiteralPath $_.FullName -Destination $target -Recurse -Force}}
    if($stopped -and -not $healthy){
        Stop-Service $service -ErrorAction SilentlyContinue
        (Get-Service $service).WaitForStatus('Stopped',[TimeSpan]::FromSeconds(45))
        $restore=if($migrated){$rollback}else{$original}
        Copy-Item -LiteralPath $restore -Destination $liveJar -Force
        Start-Service $service
        Wait-Healthy
        Write-Warning "Previous backend restored. Successful additive migration, if applied, is retained. Backup: $backup"
    } elseif($healthy) {
        # Preserve the healthy backend and its evidence; publishing can be retried safely.
        Write-Warning "Frontend restored; healthy tour-capable backend and migration retained. Rerun this script to retry publication. Backup: $backup"
    }
    throw $failure
} finally {
    $env:PGPASSWORD=$oldPg; $env:HRMS_MIGRATION_PASSWORD=$oldMigration
    $credential=$null; if($password){$password.Dispose()}
}
