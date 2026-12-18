#requires -RunAsAdministrator
[CmdletBinding()]
param([string]$HealthUri='http://127.0.0.1:8080/actuator/health', [string]$FrontendUri='http://127.0.0.1:8090')
$ErrorActionPreference='Stop'
$root=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
$payload=Join-Path $root 'backend/releases/imported-payroll-finalisation-20261216'
$release=Join-Path $root 'frontend/releases/imported-payroll-finalisation-20261216'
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
function Wait-AttendanceIdle {
    $diagnosticExe=Join-Path (Split-Path $settings.Application -Parent) 'jcmd.exe'
    if(-not (Test-Path -LiteralPath $diagnosticExe)){throw 'Cannot check active finalisations: jcmd.exe is unavailable. No restart performed.'}
    $deadline=(Get-Date).AddMinutes(10)
    do {
        $listener=Get-NetTCPConnection -LocalPort 8080 -State Listen | Select-Object -First 1
        if(-not $listener){throw 'Backend listener not found. No restart performed.'}
        $stack=& $diagnosticExe $listener.OwningProcess Thread.print 2>&1
        if($LASTEXITCODE -ne 0){throw 'Could not inspect active backend work. No restart performed. Run this script in Administrator PowerShell.'}
        $active=($stack -join "`n") -match 'in\.gov\.jci\.hrms\.service\.(AttendancePeriodService\.(finalise|prepare|assess)|ImportedPayrollFinalisationService\.finalise|PayrollBatchComputationService\.(processBatch|processBatchForAttempt|finalizeBatch)|PayrollBatchEditService\.editSalaryHead|CpfLedgerSyncService\.(financeApprove|disburse|syncForBatch)|RemittanceService\.(create|authorize|recordOutcome|allocate|submit|reconcile)|RemittancePostingService\.)'
        if(-not $active){return}
        if((Get-Date) -ge $deadline){throw 'Attendance, payroll or remittance work is still active after ten minutes. No restart performed; retry after it completes.'}
        Write-Host 'Attendance, payroll or remittance work is active; waiting before deployment...'
        Start-Sleep -Seconds 10
    } while($true)
}
Check-Manifest $payload (Join-Path $payload 'manifest.json')
Check-Manifest $release (Join-Path $payload 'frontend-manifest.json')
$svc=Get-Service -Name $service
if($svc.Status -ne 'Running') { throw 'Expected running UAT backend; no changes made.' }
try { if((Invoke-RestMethod -Uri $HealthUri -TimeoutSec 20).status -ne 'UP') { throw 'Backend health is not UP' } } catch { throw 'UAT backend health check failed; no changes made. Restart JciHrmsBackend, wait for startup, and retry.' }
$settings=Get-ItemProperty "HKLM:/SYSTEM/CurrentControlSet/Services/$service/Parameters"
Wait-AttendanceIdle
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
$backup=Join-Path $root ('backups/imported-payroll-finalisation-'+(Get-Date -Format 'yyyyMMdd-HHmmss-fff'))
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
    foreach($required in @('AttendancePeriodService','PayrollAttendancePeriod','PayrollBatchComputationService','SalaryTdsFinalizationGateService','RemittancePostingService')) {
        $folder='service'
        if(-not $archive.GetEntry("BOOT-INF/classes/in/gov/jci/hrms/$folder/$required.class")){throw "Active backend lacks $required; targeted deployment stopped."}
    }
    # These two services are compiled from the byte-for-byte matching installed baseline,
    # with only the payroll payment checks added. Never replace a different remittance release.
    foreach($expected in (Get-Content -LiteralPath (Join-Path $payload 'installed-remittance-base-manifest.json') -Raw | ConvertFrom-Json)) {
        $installedEntry=$archive.GetEntry('BOOT-INF/classes/'+$expected.path)
        if(-not $installedEntry){throw "Active backend lacks $($expected.path); no restart performed."}
        $stream=$installedEntry.Open()
        $digest=[Security.Cryptography.SHA256]::Create()
        try {$installedHash=[BitConverter]::ToString($digest.ComputeHash($stream)).Replace('-','')}
        finally {$stream.Dispose();$digest.Dispose()}
        $patchedHash=(Get-FileHash -LiteralPath (Join-Path $payload $expected.path) -Algorithm SHA256).Hash
        if($installedHash -ne $expected.sha256 -and $installedHash -ne $patchedHash){throw "Installed remittance class changed: $($expected.path). No restart performed."}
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
    Wait-AttendanceIdle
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
    Write-Host "SUCCESS: Imported payroll finalisation deployed; backend UP; frontend verified. Backup: $backup"
    Write-Host 'Refresh Payroll Workspace, select the imported unpaid batch and open HR Finalisation. Certify the imported figures before Finance approval and Payments & Remittance. No database migrations were applied.'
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

