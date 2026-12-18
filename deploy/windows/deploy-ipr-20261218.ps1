[CmdletBinding()]
param(
    [switch]$PrepareOnly,
    [string]$HealthUri='http://127.0.0.1:8080/actuator/health',
    [string]$FrontendUri='http://127.0.0.1:8090',
    [string]$EnvFile='E:/UAT Configuration/hrms-backend.env',
    [string]$DatabaseAdmin='postgres'
)
$ErrorActionPreference='Stop'
$root=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
$payload=Join-Path $root 'backend/releases/ipr-20261218'
$release=Join-Path $root 'frontend/releases/ipr-20261218'
$target=Join-Path $root 'frontend/dist'
$service='JciHrmsBackend'
$pgBin='C:/Program Files/PostgreSQL/18/bin'
$java='C:/Program Files/Java/jdk-21.0.12.1/bin/java.exe'
$runner=Join-Path $PSScriptRoot 'RunIprMigration.java'
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem
function Verify-Manifest([string]$directory,[string]$manifestPath) {
    # PS 5.1 emits a JSON array as one pipeline object. Do not wrap that
    # pipeline in @(...): it nests the array and turns entry.path into string[].
    $entries=ConvertFrom-Json -InputObject (Get-Content -LiteralPath $manifestPath -Raw)
    if($null -eq $entries -or $entries.Count -eq 0){throw "Empty release manifest: $manifestPath"}
    $prefix=[IO.Path]::GetFullPath($directory)+[IO.Path]::DirectorySeparatorChar
    foreach($entry in $entries) {
        if($entry.path -isnot [string] -or [string]::IsNullOrWhiteSpace($entry.path)){throw "Manifest entry must contain one path: $manifestPath"}
        $file=[IO.Path]::GetFullPath((Join-Path $directory $entry.path))
        if(-not $file.StartsWith($prefix,[StringComparison]::OrdinalIgnoreCase)){throw 'Manifest entry outside release.'}
        if((Get-FileHash -LiteralPath $file -Algorithm SHA256).Hash -ne $entry.sha256){throw "Release checksum mismatch: $($entry.path)"}
    }
}
function Fetch-Local([string]$uri) {
    $request=[Net.HttpWebRequest]::Create($uri)
    $request.Proxy=$null;$request.Timeout=10000;$request.KeepAlive=$false
    $response=$null;$reader=$null
    try{$response=$request.GetResponse();$reader=New-Object IO.StreamReader($response.GetResponseStream());return $reader.ReadToEnd()}
    finally{if($reader){$reader.Dispose()};if($response){$response.Close()}}
}
function Wait-Healthy {
    for($i=0;$i -lt 60;$i++) {
        try{if((Fetch-Local $HealthUri | ConvertFrom-Json).status -eq 'UP'){return}}catch{}
        Start-Sleep -Seconds 3
    }
    throw 'Backend did not become healthy.'
}
function Wait-BusinessIdle {
    $jcmd=Join-Path (Split-Path $settings.Application -Parent) 'jcmd.exe'
    if(-not(Test-Path -LiteralPath $jcmd)){throw 'Cannot inspect active payroll/attendance work; no restart performed.'}
    $deadline=(Get-Date).AddMinutes(10)
    do {
        $listener=Get-NetTCPConnection -LocalPort 8080 -State Listen | Select-Object -First 1
        if(-not $listener){throw 'Backend listener missing; no restart performed.'}
        $stack=& $jcmd $listener.OwningProcess Thread.print 2>&1
        if($LASTEXITCODE -ne 0){throw 'Cannot inspect active backend work. Run in Administrator PowerShell.'}
        $active=($stack -join "`n") -match 'in\.gov\.jci\.hrms\.service\.(AttendancePeriodService\.(finalise|prepare|assess)|ImportedPayrollFinalisationService\.finalise|PayrollBatchComputationService\.(processBatch|processBatchForAttempt|finalizeBatch)|PayrollBatchEditService\.editSalaryHead|CpfLedgerSyncService\.(financeApprove|disburse|syncForBatch)|RemittanceService\.(create|authorize|recordOutcome|allocate|submit|reconcile)|RemittancePostingService\.|PayrollSalarySlipDispatchOrchestrator\.|PayrollSalarySlipDispatchService\.(processOneRecipient|startDispatch))'
        if(-not $active){return}
        if((Get-Date) -ge $deadline){throw 'Attendance/payroll/payment work is still active. No restart performed.'}
        Write-Host 'Waiting for active payroll, attendance or payment work to finish...'
        Start-Sleep -Seconds 10
    }while($true)
}
function Patch-Jar($jar,$entries) {
    $archive=[IO.Compression.ZipFile]::Open($jar,[IO.Compression.ZipArchiveMode]::Update)
    try {
        foreach($entry in $entries) {
            $name='BOOT-INF/classes/'+$entry.path
            $old=$archive.GetEntry($name);if($old){$old.Delete()}
            [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($archive,(Join-Path $payload $entry.path),$name)|Out-Null
        }
    }finally{$archive.Dispose()}
}
function Copy-AppliedIprHistory([string[]]$versions,[string]$stageJar,[string]$rollbackJar,[string]$sqlDirectory) {
    $known=@{
        '293.1'='V293_1__audited_manual_leave_punch_removal.sql'
        '293.2'='V293_2__audited_source_punch_2959_removal.sql'
    }
    foreach($version in $versions){
        if(-not $known.ContainsKey($version)){throw "Unreviewed compatibility migration V$version"}
        $filename=$known[$version]
        $source=Join-Path $payload ('compatibility/db/migration/'+$filename)
        Copy-Item -LiteralPath $source -Destination (Join-Path $sqlDirectory $filename) -Force
        foreach($jar in @($stageJar,$rollbackJar)){
            $archive=[IO.Compression.ZipFile]::Open($jar,[IO.Compression.ZipArchiveMode]::Update)
            try{
                $name='BOOT-INF/classes/db/migration/'+$filename
                $old=$archive.GetEntry($name);if($old){$old.Delete()}
                [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($archive,$source,$name)|Out-Null
            }finally{$archive.Dispose()}
        }
    }
}
Verify-Manifest $payload (Join-Path $payload 'manifest.json')
Verify-Manifest $release (Join-Path $payload 'frontend-manifest.json')
Verify-Manifest $root (Join-Path $payload 'deployment-tools-manifest.json')
$manifest=ConvertFrom-Json -InputObject (Get-Content -LiteralPath (Join-Path $payload 'manifest.json') -Raw)
foreach($entry in $manifest){if($entry.path -notmatch '^(in/gov/jci/hrms/ipr/[A-Za-z0-9$]+\.class|db/migration/V294__ipr_annual_returns\.sql|compatibility/db/migration/V293_(1__audited_manual_leave_punch_removal|2__audited_source_punch_2959_removal)\.sql)$'){throw 'Unexpected file in additive IPR release.'}}
$runtimeManifest=@($manifest|Where-Object {$_.path -notlike 'compatibility/*'})
$newAsset=[regex]::Match((Get-Content -LiteralPath (Join-Path $release 'index.html') -Raw),'/assets/index-[^" ]+\.js').Value
if(-not $newAsset){throw 'Frontend entry asset missing.'}
if($PrepareOnly){Write-Host "PREPARED: $($manifest.Count) IPR backend files, frontend assets and deployment tools verified. No live changes performed. Frontend: $newAsset";return}
$principal=New-Object Security.Principal.WindowsPrincipal([Security.Principal.WindowsIdentity]::GetCurrent())
if(-not $principal.IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)){throw 'Administrator PowerShell is required to read and restart JciHrmsBackend. No live changes performed.'}
if($DatabaseAdmin -notmatch '^[A-Za-z_][A-Za-z0-9_]*$'){throw 'Unexpected database administrator account.'}
if((Get-Service $service).Status -ne 'Running'){throw 'Expected running UAT backend; no live changes performed.'}
if((Fetch-Local $HealthUri|ConvertFrom-Json).status -ne 'UP'){throw 'Backend not healthy; no live changes performed.'}
$settings=Get-ItemProperty "HKLM:/SYSTEM/CurrentControlSet/Services/$service/Parameters"
$match=[regex]::Match($settings.AppParameters,'(?i)(?:^|\s)-jar\s+(?:"([^"]+)"|(\S+))')
if(-not $match.Success){throw 'Cannot identify service JAR.'}
$argument=if($match.Groups[1].Success){$match.Groups[1].Value}else{$match.Groups[2].Value}
$liveJar=if([IO.Path]::IsPathRooted($argument)){$argument}else{Join-Path $settings.AppDirectory $argument}
$liveJar=[IO.Path]::GetFullPath($liveJar)
if(-not $liveJar.StartsWith((Join-Path $root 'backend')+[IO.Path]::DirectorySeparatorChar,[StringComparison]::OrdinalIgnoreCase)){throw 'Service JAR is outside backend workspace.'}
$baseline=Get-Content -LiteralPath (Join-Path $payload 'baseline.json') -Raw|ConvertFrom-Json
$originalHash=(Get-FileHash -LiteralPath $liveJar -Algorithm SHA256).Hash
if($originalHash -ne $baseline.sha256){throw 'Installed backend differs from the release used for compatibility checks. No live changes performed; rebuild against the current service JAR.'}
$oldIndex=Get-Content -LiteralPath (Join-Path $target 'index.html') -Raw
$oldAsset=[regex]::Match($oldIndex,'/assets/index-[^" ]+\.js').Value
if(-not $oldAsset -or -not (Fetch-Local $FrontendUri).Contains($oldAsset)){throw 'Served frontend differs from frontend/dist.'}
$config=@{}
function Read-Settings($lines){foreach($line in $lines){if($line -match '^\s*([^#=\s]+)=(.*)$'){$config[$Matches[1]]=$Matches[2]}}}
if(Test-Path -LiteralPath $EnvFile){Read-Settings (Get-Content -LiteralPath $EnvFile)}
foreach($line in @($settings.AppEnvironmentExtra)){if($line -like '@*'){Read-Settings (Get-Content -LiteralPath $line.Substring(1))}else{Read-Settings @($line)}}
if(-not $config['SPRING_DATASOURCE_URL'] -or -not $config['SPRING_DATASOURCE_USERNAME']){throw 'Service database configuration is unavailable.'}
$dbUri=[Uri]($config['SPRING_DATASOURCE_URL'] -replace '^jdbc:','')
if($dbUri.Host -notin @('localhost','127.0.0.1','::1')){throw 'Expected local UAT database.'}
$appRole=$config['SPRING_DATASOURCE_USERNAME']
if($appRole -notmatch '^[A-Za-z_][A-Za-z0-9_]*$'){throw 'Unexpected application database account.'}
$port=if($dbUri.Port -gt 0){$dbUri.Port}else{5432}
$pgArgs=@('-h',$dbUri.Host,'-p',"$port",'-U',$DatabaseAdmin,'-d',$dbUri.AbsolutePath.TrimStart('/'),'-w')
Wait-BusinessIdle
$backup=Join-Path $root ('backups/ipr-'+(Get-Date -Format 'yyyyMMdd-HHmmss-fff'))
$lib=Join-Path $backup 'lib';$sql=Join-Path $backup 'sql'
New-Item -ItemType Directory -Path $backup,$lib,$sql|Out-Null
$original=Join-Path $backup 'backend-original.jar';$staged=Join-Path $backup 'backend-ipr.jar';$rollback=Join-Path $backup 'backend-rollback-compatible.jar'
Copy-Item -LiteralPath $liveJar -Destination $original
Copy-Item -LiteralPath $liveJar -Destination $staged
Copy-Item -LiteralPath $target -Destination (Join-Path $backup 'frontend') -Recurse
Patch-Jar $staged $runtimeManifest
Copy-Item -LiteralPath $original -Destination $rollback
Patch-Jar $rollback @($runtimeManifest|Where-Object {$_.path -eq 'db/migration/V294__ipr_annual_returns.sql'})
$archive=[IO.Compression.ZipFile]::OpenRead($staged)
try{
    foreach($entry in $archive.Entries){
        if($entry.FullName -like 'BOOT-INF/lib/*.jar'){[IO.Compression.ZipFileExtensions]::ExtractToFile($entry,(Join-Path $lib $entry.Name),$true)}
        elseif($entry.FullName -like 'BOOT-INF/classes/db/migration/*.sql'){[IO.Compression.ZipFileExtensions]::ExtractToFile($entry,(Join-Path $sql $entry.Name),$true)}
    }
}finally{$archive.Dispose()}
$oldPg=$env:PGPASSWORD;$oldMigration=$env:HRMS_MIGRATION_PASSWORD
$stopped=$false;$migrated=$false;$frontTouched=$false
try{
    $secret=Read-Host "Database password for $DatabaseAdmin" -AsSecureString
    $credential=New-Object Management.Automation.PSCredential($DatabaseAdmin,$secret)
    $env:PGPASSWORD=$credential.GetNetworkCredential().Password;$env:HRMS_MIGRATION_PASSWORD=$env:PGPASSWORD
    $before=& (Join-Path $pgBin 'psql.exe') @pgArgs -X -At -v ON_ERROR_STOP=1 -c 'SELECT version FROM flyway_schema_history WHERE success AND version IS NOT NULL ORDER BY installed_rank DESC LIMIT 1;'
    if($LASTEXITCODE -ne 0 -or "$before".Trim() -notin @('293','293.1','293.2')){throw "Expected reviewed schema V293, V293.1 or V293.2; got V$before. No restart performed."}
    # Preserve only point-migration resources already present in the database.
    # Flyway validates their checksums, but cannot replay these applied corrections.
    $appliedCompatibility=& (Join-Path $pgBin 'psql.exe') @pgArgs -X -At -v ON_ERROR_STOP=1 -c "SELECT version FROM flyway_schema_history WHERE success AND version IN ('293.1','293.2') ORDER BY installed_rank;"
    if($LASTEXITCODE -ne 0){throw 'Cannot inspect applied point migrations; no restart performed.'}
    Copy-AppliedIprHistory @($appliedCompatibility|Where-Object {-not [string]::IsNullOrWhiteSpace($_)}) $staged $rollback $sql
    & $java -cp (Join-Path $lib '*') $runner $config['SPRING_DATASOURCE_URL'] $DatabaseAdmin $sql validate
    if($LASTEXITCODE -ne 0){throw 'Migration validation failed; no restart performed.'}
    $dump=Join-Path $backup 'database-before.dump'
    & (Join-Path $pgBin 'pg_dump.exe') @pgArgs -Fc -f $dump
    if($LASTEXITCODE -ne 0 -or -not(Test-Path -LiteralPath $dump) -or (Get-Item -LiteralPath $dump).Length -eq 0){throw 'Database backup failed; no restart performed.'}
    & (Join-Path $pgBin 'pg_restore.exe') --list $dump|Out-Null
    if($LASTEXITCODE -ne 0){throw 'Database backup verification failed.'}
    if((Get-FileHash -LiteralPath $liveJar -Algorithm SHA256).Hash -ne $originalHash){throw 'Backend JAR changed during preparation.'}
    Wait-BusinessIdle
    Write-Host "Backup verified: $backup. Deploying IPR migration V294."
    $stopped=$true;Stop-Service $service;(Get-Service $service).WaitForStatus('Stopped',[TimeSpan]::FromSeconds(45))
    & $java -cp (Join-Path $lib '*') $runner $config['SPRING_DATASOURCE_URL'] $DatabaseAdmin $sql migrate
    if($LASTEXITCODE -ne 0){throw 'IPR migration failed.'}
    $migrated=$true
    $grants='GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE public.ipr_cycles, public.ipr_cycle_employees, public.ipr_returns, public.ipr_revisions, public.ipr_access_log, public.ipr_email_queue TO "'+$appRole+'"; GRANT USAGE, SELECT ON SEQUENCE public.ipr_returns_id_seq, public.ipr_access_log_id_seq, public.ipr_email_queue_id_seq TO "'+$appRole+'";'
    & (Join-Path $pgBin 'psql.exe') @pgArgs -X -v ON_ERROR_STOP=1 -c $grants
    if($LASTEXITCODE -ne 0){throw 'IPR table/sequence permission grant failed.'}
    $verified=& (Join-Path $pgBin 'psql.exe') @pgArgs -X -At -v ON_ERROR_STOP=1 -c "SELECT count(*) FROM flyway_schema_history WHERE version='294' AND script='V294__ipr_annual_returns.sql' AND success;"
    if($LASTEXITCODE -ne 0 -or "$verified".Trim() -ne '1'){throw 'IPR migration record not verified.'}
    Copy-Item -LiteralPath $staged -Destination $liveJar -Force
    Start-Service $service;Wait-Healthy
    # Initial deployment must not open a collection or queue employee mail.
    $probe=& (Join-Path $pgBin 'psql.exe') @pgArgs -X -At -v ON_ERROR_STOP=1 -c "SELECT (SELECT count(*) FROM ipr_cycles)||':'||(SELECT count(*) FROM ipr_email_queue);"
    if($LASTEXITCODE -ne 0 -or "$probe".Trim() -ne '0:0'){throw 'Unexpected IPR cycle or outbound email found after initial migration.'}
    $frontTouched=$true
    Get-ChildItem -LiteralPath $release -Force|Where-Object Name -ne 'index.html'|ForEach-Object{Copy-Item -LiteralPath $_.FullName -Destination $target -Recurse -Force}
    Copy-Item -LiteralPath (Join-Path $release 'index.html') -Destination (Join-Path $target 'index.html') -Force
    if(-not(Fetch-Local $FrontendUri).Contains($newAsset)){throw 'Served frontend verification failed.'}
    [void](Fetch-Local ($FrontendUri.TrimEnd('/')+$newAsset))
    foreach($route in @('/self-service/ipr','/hr/ipr','/vigilance/ipr')){[void](Fetch-Local ($FrontendUri.TrimEnd('/')+$route))}
    Write-Host "SUCCESS: IPR V294 deployed; backend UP; frontend verified. Backup: $backup"
    Write-Host 'Refresh HRMS. My IPR is on the employee dashboard; authorised HR users see IPR Workspace. No collection was opened and no email was sent.'
}catch{
    $failure=$_
    if($stopped){
        Stop-Service $service -ErrorAction SilentlyContinue
        (Get-Service $service).WaitForStatus('Stopped',[TimeSpan]::FromSeconds(45))
        $restore=if($migrated){$rollback}else{$original}
        Copy-Item -LiteralPath $restore -Destination $liveJar -Force
        if($frontTouched){Get-ChildItem -LiteralPath (Join-Path $backup 'frontend') -Force|ForEach-Object{Copy-Item -LiteralPath $_.FullName -Destination $target -Recurse -Force}}
        Start-Service $service;Wait-Healthy
        Write-Warning "Previous application release restored. Additive IPR schema is retained if migration completed. Backup: $backup"
    }
    throw $failure
}finally{$env:PGPASSWORD=$oldPg;$env:HRMS_MIGRATION_PASSWORD=$oldMigration;$credential=$null;$secret=$null}
