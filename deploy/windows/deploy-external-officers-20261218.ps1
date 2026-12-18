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
$payload=Join-Path $root 'backend/releases/external-officers-20261218'
$release=Join-Path $root 'frontend/releases/external-officers-20261218'
$target=Join-Path $root 'frontend/dist'
$service='JciHrmsBackend'
$pgBin='C:/Program Files/PostgreSQL/18/bin'
$runner=Join-Path $PSScriptRoot 'RunExternalOfficerMigration.java'
$receiptPath=Join-Path $PSScriptRoot 'external-officers-20261218-result.json'
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem

function Verify-Manifest([string]$directory,[string]$manifestPath) {
    $entries=ConvertFrom-Json -InputObject (Get-Content -LiteralPath $manifestPath -Raw)
    if($null -eq $entries -or $entries.Count -eq 0){throw "Empty manifest: $manifestPath"}
    $prefix=[IO.Path]::GetFullPath($directory)+[IO.Path]::DirectorySeparatorChar
    foreach($entry in $entries){
        if($entry.path -isnot [string] -or [string]::IsNullOrWhiteSpace($entry.path)){throw 'Invalid release path.'}
        $file=[IO.Path]::GetFullPath((Join-Path $directory $entry.path))
        if(-not $file.StartsWith($prefix,[StringComparison]::OrdinalIgnoreCase)){throw 'Release path is outside the package.'}
        if((Get-FileHash -LiteralPath $file -Algorithm SHA256).Hash -ne $entry.sha256){throw "Release checksum mismatch: $($entry.path)"}
    }
}
function Fetch-Local([string]$uri){
    $request=[Net.HttpWebRequest]::Create($uri);$request.Proxy=$null;$request.Timeout=10000;$request.KeepAlive=$false
    $response=$null;$reader=$null
    try{$response=$request.GetResponse();$reader=New-Object IO.StreamReader($response.GetResponseStream());return $reader.ReadToEnd()}
    finally{if($reader){$reader.Dispose()};if($response){$response.Close()}}
}
function Wait-Healthy {
    for($i=0;$i -lt 60;$i++){
        try{if((Fetch-Local $HealthUri|ConvertFrom-Json).status -eq 'UP'){return}}catch{}
        Start-Sleep -Seconds 3
    }
    throw 'Backend did not become healthy.'
}
function Wait-BusinessIdle {
    $jcmd=Join-Path (Split-Path $java -Parent) 'jcmd.exe'
    if(-not(Test-Path -LiteralPath $jcmd)){throw 'Cannot inspect active business work; no restart performed.'}
    $deadline=(Get-Date).AddMinutes(10)
    do{
        $listener=Get-NetTCPConnection -LocalPort 8080 -State Listen|Select-Object -First 1
        if(-not $listener){throw 'Backend listener is missing; no restart performed.'}
        $stack=& $jcmd $listener.OwningProcess Thread.print 2>&1
        if($LASTEXITCODE -ne 0){throw 'Cannot inspect active backend work. Use Administrator PowerShell.'}
        $busy=($stack -join "`n") -match 'in\.gov\.jci\.hrms\.service\.(AttendancePeriodService\.(finalise|prepare|assess)|ImportedPayrollFinalisationService\.finalise|PayrollBatchComputationService\.(processBatch|processBatchForAttempt|finalizeBatch)|PayrollBatchEditService\.editSalaryHead|CpfLedgerSyncService\.(financeApprove|disburse|syncForBatch)|RemittanceService\.(create|authorize|recordOutcome|allocate|submit|reconcile)|RemittancePostingService\.|PayrollSalarySlipDispatchOrchestrator\.|PayrollSalarySlipDispatchService\.(processOneRecipient|startDispatch))'
        if(-not $busy){return}
        if((Get-Date) -ge $deadline){throw 'Business processing is still active; no restart performed.'}
        Write-Host 'Waiting for payroll, attendance or payment processing to finish...'
        Start-Sleep -Seconds 10
    }while($true)
}
function Patch-Jar([string]$jar,$entries){
    $archive=[IO.Compression.ZipFile]::Open($jar,[IO.Compression.ZipArchiveMode]::Update)
    try{foreach($entry in $entries){
        $name='BOOT-INF/classes/'+$entry.path
        $old=$archive.GetEntry($name);if($old){$old.Delete()}
        [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($archive,(Join-Path $payload $entry.path),$name)|Out-Null
    }}finally{$archive.Dispose()}
}
function Copy-Frontend([string]$source,[string]$destination){
    # Existing hashed assets remain available to already-open tabs. Publish index and service worker last.
    foreach($file in Get-ChildItem -LiteralPath $source -File -Recurse){
        $relative=$file.FullName.Substring($source.Length).TrimStart([char[]]'\/')
        if($relative -in @('index.html','sw.js')){continue}
        $dest=Join-Path $destination $relative
        $null=New-Item -ItemType Directory -Path (Split-Path $dest -Parent) -Force
        Copy-Item -LiteralPath $file.FullName -Destination $dest -Force
    }
    foreach($name in @('index.html','sw.js')){
        $sourceFile=Join-Path $source $name
        if(-not(Test-Path -LiteralPath $sourceFile)){continue}
        $dest=Join-Path $destination $name;$temporary=$dest+'.external-officers-new'
        Copy-Item -LiteralPath $sourceFile -Destination $temporary -Force
        if(Test-Path -LiteralPath $dest){[IO.File]::Replace($temporary,$dest,[System.Management.Automation.Language.NullString]::Value)}else{[IO.File]::Move($temporary,$dest)}
    }
}

Verify-Manifest $payload (Join-Path $payload 'manifest.json')
Verify-Manifest $release (Join-Path $payload 'frontend-manifest.json')
Verify-Manifest $root (Join-Path $payload 'deployment-tools-manifest.json')
$manifest=ConvertFrom-Json -InputObject (Get-Content -LiteralPath (Join-Path $payload 'manifest.json') -Raw)
foreach($entry in $manifest){
    if($entry.path -notmatch '^(in/gov/jci/hrms/[A-Za-z0-9_/$]+\.class|db/migration/V295__external_officers_and_reporting_authorities\.sql)$'){throw 'Unexpected backend release content.'}
}
$expectedIndex=Get-Content -LiteralPath (Join-Path $release 'index.html') -Raw
$newAsset=[regex]::Match($expectedIndex,'src="(/assets/[^" ]+\.js)"').Groups[1].Value
if(-not $newAsset){throw 'Frontend entry asset is missing.'}
if($PrepareOnly){Write-Host "PREPARED: $($manifest.Count) backend files, frontend checksums and deployment tools verified. No live changes performed.";return}

$principal=New-Object Security.Principal.WindowsPrincipal([Security.Principal.WindowsIdentity]::GetCurrent())
if(-not $principal.IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)){throw 'Administrator PowerShell is required to access and restart JciHrmsBackend. No live changes performed.'}
if($DatabaseAdmin -notmatch '^[A-Za-z_][A-Za-z0-9_]*$'){throw 'Unexpected database administrator account.'}
if((Get-Service $service).Status -ne 'Running'){throw 'Expected running UAT backend; no live changes performed.'}
if((Fetch-Local $HealthUri|ConvertFrom-Json).status -ne 'UP'){throw 'Backend is not healthy; no live changes performed.'}
$settings=Get-ItemProperty "HKLM:/SYSTEM/CurrentControlSet/Services/$service/Parameters"
$java=$settings.Application.Trim('"')
if(-not(Test-Path -LiteralPath $java)){throw 'Configured Java executable is missing.'}
$match=[regex]::Match($settings.AppParameters,'(?i)(?:^|\s)-jar\s+(?:"([^"]+)"|(\S+))')
if(-not $match.Success){throw 'Cannot identify the configured service JAR.'}
$argument=if($match.Groups[1].Success){$match.Groups[1].Value}else{$match.Groups[2].Value}
$liveJar=if([IO.Path]::IsPathRooted($argument)){$argument}else{Join-Path $settings.AppDirectory $argument}
$liveJar=[IO.Path]::GetFullPath($liveJar)
if(-not $liveJar.StartsWith((Join-Path $root 'backend')+[IO.Path]::DirectorySeparatorChar,[StringComparison]::OrdinalIgnoreCase)){throw 'Configured JAR is outside the backend workspace.'}
$baseline=Get-Content -LiteralPath (Join-Path $payload 'baseline.json') -Raw|ConvertFrom-Json
$originalHash=(Get-FileHash -LiteralPath $liveJar -Algorithm SHA256).Hash
if($originalHash -ne $baseline.sha256){throw 'Installed backend differs from the compatibility-checked baseline. No live changes performed; prepare against the current service JAR.'}
$oldIndex=Get-Content -LiteralPath (Join-Path $target 'index.html') -Raw
$oldAsset=[regex]::Match($oldIndex,'src="(/assets/[^" ]+\.js)"').Groups[1].Value
if(-not $oldAsset -or -not(Fetch-Local $FrontendUri).Contains($oldAsset)){throw 'Served frontend differs from frontend/dist.'}

$config=@{}
function Read-Settings($lines){foreach($line in $lines){if($line -match '^\s*([^#=\s]+)=(.*)$'){$config[$Matches[1]]=$Matches[2]}}}
if(Test-Path -LiteralPath $EnvFile){Read-Settings (Get-Content -LiteralPath $EnvFile)}
foreach($line in @($settings.AppEnvironmentExtra)){if($line -like '@*'){Read-Settings (Get-Content -LiteralPath $line.Substring(1))}else{Read-Settings @($line)}}
if(-not $config['SPRING_DATASOURCE_URL'] -or -not $config['SPRING_DATASOURCE_USERNAME']){throw 'Service database configuration is unavailable.'}
$dbUri=[Uri]($config['SPRING_DATASOURCE_URL'] -replace '^jdbc:','')
if($dbUri.Host -notin @('localhost','127.0.0.1','::1')){throw 'Expected the local UAT database.'}
$appRole=$config['SPRING_DATASOURCE_USERNAME']
if($appRole -notmatch '^[A-Za-z_][A-Za-z0-9_]*$'){throw 'Unexpected application database account.'}
$port=if($dbUri.Port -gt 0){$dbUri.Port}else{5432}
$pgArgs=@('-h',$dbUri.Host,'-p',"$port",'-U',$DatabaseAdmin,'-d',$dbUri.AbsolutePath.TrimStart('/'),'-w')
Wait-BusinessIdle

$backup=Join-Path $root ('backups/external-officers-'+(Get-Date -Format 'yyyyMMdd-HHmmss-fff'))
$lib=Join-Path $backup 'lib';$sql=Join-Path $backup 'sql'
New-Item -ItemType Directory -Path $backup,$lib,$sql|Out-Null
$original=Join-Path $backup 'backend-original.jar';$staged=Join-Path $backup 'backend-external-officers.jar';$rollback=Join-Path $backup 'backend-rollback-compatible.jar'
Copy-Item -LiteralPath $liveJar -Destination $original
Copy-Item -LiteralPath $liveJar -Destination $staged
Copy-Item -LiteralPath $target -Destination (Join-Path $backup 'frontend') -Recurse
Patch-Jar $staged $manifest
Copy-Item -LiteralPath $original -Destination $rollback
# Retain the migration checksum and additive personnel enum/entity when restoring the old application.
Patch-Jar $rollback @($manifest|Where-Object {$_.path -in @('db/migration/V295__external_officers_and_reporting_authorities.sql','in/gov/jci/hrms/entity/EmploymentCategory.class','in/gov/jci/hrms/entity/Employee.class')})
$archive=[IO.Compression.ZipFile]::OpenRead($staged)
try{foreach($entry in $archive.Entries){
    if($entry.FullName -like 'BOOT-INF/lib/*.jar'){[IO.Compression.ZipFileExtensions]::ExtractToFile($entry,(Join-Path $lib $entry.Name),$true)}
    elseif($entry.FullName -like 'BOOT-INF/classes/db/migration/*.sql'){[IO.Compression.ZipFileExtensions]::ExtractToFile($entry,(Join-Path $sql $entry.Name),$true)}
}}finally{$archive.Dispose()}

$oldPg=$env:PGPASSWORD;$oldMigration=$env:HRMS_MIGRATION_PASSWORD
$stopped=$false;$migrated=$false;$frontTouched=$false;$credential=$null;$secret=$null
try{
    # Reuse an already-configured administrator credential when the service uses that same account.
    if($appRole -eq $DatabaseAdmin -and $config['SPRING_DATASOURCE_PASSWORD']){$env:PGPASSWORD=$config['SPRING_DATASOURCE_PASSWORD']}
    else{$secret=Read-Host "Database password for $DatabaseAdmin" -AsSecureString;$credential=New-Object Management.Automation.PSCredential($DatabaseAdmin,$secret);$env:PGPASSWORD=$credential.GetNetworkCredential().Password}
    $env:HRMS_MIGRATION_PASSWORD=$env:PGPASSWORD
    $before=& (Join-Path $pgBin 'psql.exe') @pgArgs -X -At -v ON_ERROR_STOP=1 -c 'SELECT version FROM flyway_schema_history WHERE success AND version IS NOT NULL ORDER BY installed_rank DESC LIMIT 1;'
    if($LASTEXITCODE -ne 0 -or "$before".Trim() -ne '294'){throw "Expected schema V294; found V$before. No restart performed."}
    & $java -cp (Join-Path $lib '*') $runner $config['SPRING_DATASOURCE_URL'] $DatabaseAdmin $sql validate
    if($LASTEXITCODE -ne 0){throw 'Migration validation failed; no restart performed.'}
    $dump=Join-Path $backup 'database-before.dump'
    & (Join-Path $pgBin 'pg_dump.exe') @pgArgs -Fc -f $dump
    if($LASTEXITCODE -ne 0 -or -not(Test-Path -LiteralPath $dump) -or (Get-Item -LiteralPath $dump).Length -eq 0){throw 'Database backup failed; no restart performed.'}
    & (Join-Path $pgBin 'pg_restore.exe') --list $dump|Out-Null
    if($LASTEXITCODE -ne 0){throw 'Database backup verification failed.'}
    if((Get-FileHash -LiteralPath $liveJar -Algorithm SHA256).Hash -ne $originalHash){throw 'Backend JAR changed during release preparation.'}
    Wait-BusinessIdle
    Write-Host "Backup verified: $backup. Deploying external officers and role separation, V295."
    $stopped=$true;Stop-Service $service;(Get-Service $service).WaitForStatus('Stopped',[TimeSpan]::FromSeconds(45))
    & $java -cp (Join-Path $lib '*') $runner $config['SPRING_DATASOURCE_URL'] $DatabaseAdmin $sql migrate
    if($LASTEXITCODE -ne 0){throw 'External-officer migration failed.'}
    $migrated=$true
    $grants='GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE public.external_officer_tenures, public.employee_reporting_authorities TO "'+$appRole+'"; GRANT USAGE, SELECT ON SEQUENCE public.external_officer_code_seq, public.external_officer_tenures_id_seq, public.employee_reporting_authorities_id_seq TO "'+$appRole+'"; GRANT EXECUTE ON FUNCTION public.guard_external_officer_employee_benefits(), public.guard_external_officer_category() TO "'+$appRole+'";'
    & (Join-Path $pgBin 'psql.exe') @pgArgs -X -v ON_ERROR_STOP=1 -c $grants
    if($LASTEXITCODE -ne 0){throw 'External-officer table/sequence permission grants failed.'}
    $verified=& (Join-Path $pgBin 'psql.exe') @pgArgs -X -At -v ON_ERROR_STOP=1 -c "SELECT count(*) FROM flyway_schema_history WHERE version='295' AND script='V295__external_officers_and_reporting_authorities.sql' AND success;"
    if($LASTEXITCODE -ne 0 -or "$verified".Trim() -ne '1'){throw 'V295 migration history was not verified.'}
    Copy-Item -LiteralPath $staged -Destination $liveJar -Force
    Start-Service $service;Wait-Healthy
    $frontTouched=$true;Copy-Frontend $release $target
    Verify-Manifest $target (Join-Path $payload 'frontend-manifest.json')
    if((Fetch-Local $FrontendUri) -ne $expectedIndex){throw 'Served frontend entrypoint differs from the release.'}
    [void](Fetch-Local ($FrontendUri.TrimEnd('/')+$newAsset))
    foreach($route in @('/onboarding/new','/admin/users','/admin/master/functional-roles','/pims/post-management/authority')){[void](Fetch-Local ($FrontendUri.TrimEnd('/')+$route))}
    $receipt=[ordered]@{status='SUCCESS';release='external-officers-20261218';schema='295';backend='UP';frontend='VERIFIED';backup=$backup;backendSha256=(Get-FileHash -LiteralPath $liveJar -Algorithm SHA256).Hash;frontendAsset=$newAsset;completedAt=(Get-Date).ToString('o')}
    $receipt|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $backup 'deployment-result.json') -Encoding UTF8
    $receipt|ConvertTo-Json|Set-Content -LiteralPath $receiptPath -Encoding UTF8
    Write-Host "SUCCESS: External officers V295 and role separation deployed; backend UP; frontend verified. Backup: $backup"
    Write-Host 'Refresh HRMS. Onboard Employee > External Officer / Reporting Authority.'
}catch{
    $failure=$_
    if($stopped){
        try{
            Stop-Service $service -ErrorAction SilentlyContinue
            (Get-Service $service).WaitForStatus('Stopped',[TimeSpan]::FromSeconds(45))
            $restore=if($migrated){$rollback}else{$original}
            Copy-Item -LiteralPath $restore -Destination $liveJar -Force
            if($frontTouched){Copy-Frontend (Join-Path $backup 'frontend') $target}
            Start-Service $service;Wait-Healthy
            Write-Warning "Previous application restored. Additive V295 schema is retained if migration completed. Backup: $backup"
        }catch{Write-Warning "Automatic application restore did not become healthy. Preserve backup $backup. $($_.Exception.Message)"}
    }
    $receipt=[ordered]@{status='FAILED';release='external-officers-20261218';migrationCompleted=$migrated;backup=$backup;error=$failure.Exception.Message;completedAt=(Get-Date).ToString('o')}
    $receipt|ConvertTo-Json|Set-Content -LiteralPath $receiptPath -Encoding UTF8
    throw $failure
}finally{$env:PGPASSWORD=$oldPg;$env:HRMS_MIGRATION_PASSWORD=$oldMigration;$credential=$null;$secret=$null}
