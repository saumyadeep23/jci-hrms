#requires -RunAsAdministrator
[CmdletBinding()]
param([string]$HealthUri='http://127.0.0.1:8080/actuator/health', [string]$FrontendUri='http://127.0.0.1:8090')
$ErrorActionPreference='Stop'
$root=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
$payload=Join-Path $root 'backend/releases/bas-official-duty-optional-ref-20261207'
$release=Join-Path $root 'frontend/releases/bas-official-duty-optional-ref-20261207'
$target=Join-Path $root 'frontend/dist'
$service='JciHrmsBackend'
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem
function Check-Manifest($directory,$manifestPath) {
    foreach($entry in (Get-Content -LiteralPath $manifestPath -Raw | ConvertFrom-Json)) {
        if((Get-FileHash -LiteralPath (Join-Path $directory $entry.path) -Algorithm SHA256).Hash -ne $entry.sha256) { throw "Release checksum mismatch: $($entry.path)" }
    }
}
function Wait-Healthy {
    for($i=0;$i -lt 40;$i++) {
        try { if((Invoke-RestMethod -Uri $HealthUri -TimeoutSec 3).status -eq 'UP') { return } } catch { }
        Start-Sleep -Seconds 3
    }
    throw 'Backend health check failed.'
}
Check-Manifest $payload (Join-Path $payload 'manifest.json')
Check-Manifest $release (Join-Path $payload 'frontend-manifest.json')
$svc=Get-Service -Name $service
if($svc.Status -ne 'Running') { throw 'Expected running UAT backend; no changes made.' }
try { if((Invoke-RestMethod -Uri $HealthUri -TimeoutSec 20).status -ne 'UP') { throw 'Backend health is not UP' } } catch { throw 'UAT backend health check failed; no changes made. Restart JciHrmsBackend, wait for startup, and retry.' }
$settings=Get-ItemProperty "HKLM:/SYSTEM/CurrentControlSet/Services/$service/Parameters"
$match=[regex]::Match($settings.AppParameters,'(?i)(?:^|\s)-jar\s+(?:"([^"]+)"|(\S+))')
if(-not $match.Success) { throw 'Cannot identify active backend JAR.' }
$argument=if($match.Groups[1].Success){$match.Groups[1].Value}else{$match.Groups[2].Value}
$liveJar=if([IO.Path]::IsPathRooted($argument)){$argument}else{Join-Path $settings.AppDirectory $argument}
$liveJar=[IO.Path]::GetFullPath($liveJar)
if(-not $liveJar.StartsWith((Join-Path $root 'backend')+[IO.Path]::DirectorySeparatorChar,[StringComparison]::OrdinalIgnoreCase)){throw 'Backend JAR is outside project.'}
$oldIndex=Get-Content -LiteralPath (Join-Path $target 'index.html') -Raw
$oldAsset=[regex]::Match($oldIndex,'/assets/index-[^" ]+\.js').Value
$newAsset=[regex]::Match((Get-Content -LiteralPath (Join-Path $release 'index.html') -Raw),'/assets/index-[^" ]+\.js').Value
if(-not $oldAsset -or -not $newAsset){throw 'Frontend entry point missing.'}
if(-not (Invoke-WebRequest -Uri $FrontendUri -UseBasicParsing -TimeoutSec 10).Content.Contains($oldAsset)){throw 'Served frontend differs from frontend/dist.'}
$backup=Join-Path $root ('backups/bas-official-duty-optional-ref-'+(Get-Date -Format 'yyyyMMdd-HHmmss-fff'))
New-Item -ItemType Directory -Path $backup | Out-Null
$original=Join-Path $backup 'backend-original.jar'
$staged=Join-Path $backup 'backend-patched.jar'
$originalHash=(Get-FileHash -LiteralPath $liveJar -Algorithm SHA256).Hash
Copy-Item -LiteralPath $liveJar -Destination $original
Copy-Item -LiteralPath $liveJar -Destination $staged
Copy-Item -LiteralPath $target -Destination (Join-Path $backup 'frontend') -Recurse
$archive=[IO.Compression.ZipFile]::Open($staged,[IO.Compression.ZipArchiveMode]::Update)
try {
    # Verify dependencies of the targeted patch already exist in the active release.
    foreach($required in @('AttendanceDayLock','PayrollAttendancePeriod','AttendanceAuditService','DailyConsequence','AttendanceCorrectionService')) {
        $folder='service'
        if(-not $archive.GetEntry("BOOT-INF/classes/in/gov/jci/hrms/$folder/$required.class")){throw "Active backend lacks $required; targeted deployment stopped."}
    }
    foreach($entry in (Get-Content -LiteralPath (Join-Path $payload 'manifest.json') -Raw | ConvertFrom-Json)) {
        $name='BOOT-INF/classes/'+$entry.path
        $existing=$archive.GetEntry($name)
        if($existing){$existing.Delete()}
        [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($archive,(Join-Path $payload $entry.path),$name) | Out-Null
    }
} finally {$archive.Dispose()}
if((Get-FileHash -LiteralPath $liveJar -Algorithm SHA256).Hash -ne $originalHash){throw 'Active JAR changed during preparation.'}
$stopped=$false
$published=$false
try {
    $stopped=$true
    Stop-Service -Name $service
    (Get-Service $service).WaitForStatus('Stopped',[TimeSpan]::FromSeconds(45))
    Copy-Item -LiteralPath $staged -Destination $liveJar -Force
    Start-Service -Name $service
    Wait-Healthy
    $published=$true
    Get-ChildItem -LiteralPath $release -Force | Where-Object Name -ne 'index.html' | ForEach-Object {Copy-Item -LiteralPath $_.FullName -Destination $target -Recurse -Force}
    Copy-Item -LiteralPath (Join-Path $release 'index.html') -Destination (Join-Path $target 'index.html') -Force
    if(-not (Invoke-WebRequest -Uri $FrontendUri -UseBasicParsing -TimeoutSec 10).Content.Contains($newAsset)){throw 'Published frontend verification failed.'}
    $response=Invoke-WebRequest -Uri ($FrontendUri.TrimEnd('/')+$newAsset) -UseBasicParsing -TimeoutSec 10
    if($response.StatusCode -ne 200){throw 'Published frontend asset unavailable.'}
    Write-Host "SUCCESS: BAS HR official-duty regularisation deployed; backend UP; frontend verified. Backup: $backup"
    Write-Host 'Refresh BAS Log Import. Official duty now requires HR remarks only; order reference is optional. No database migrations were applied.'
} catch {
    $failure=$_
    if($stopped) {
        Stop-Service -Name $service -ErrorAction SilentlyContinue
        (Get-Service $service).WaitForStatus('Stopped',[TimeSpan]::FromSeconds(45))
        Copy-Item -LiteralPath $original -Destination $liveJar -Force
        if($published){Get-ChildItem -LiteralPath (Join-Path $backup 'frontend') -Force | ForEach-Object {Copy-Item -LiteralPath $_.FullName -Destination $target -Recurse -Force}}
        Start-Service -Name $service
        Wait-Healthy
        Write-Warning "Previous release restored. Backup: $backup"
    }
    throw $failure
}
