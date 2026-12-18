#requires -RunAsAdministrator
[CmdletBinding()]
param([string]$HealthUri='http://127.0.0.1:8080/actuator/health', [string]$FrontendUri='http://127.0.0.1:8090')
$ErrorActionPreference='Stop'
$root=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
$payload=Join-Path $root 'backend/releases/salary-da-ta-spl-mapping-20261216'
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
        $active=($stack -join "`n") -match 'in\.gov\.jci\.hrms\.service\.(AttendancePeriodService\.(finalise|prepare|assess)|ImportedPayrollFinalisationService\.finalise|PayrollBatchComputationService\.(processBatch|processBatchForAttempt|finalizeBatch)|PayrollBatchEditService\.editSalaryHead|CpfLedgerSyncService\.(financeApprove|disburse|syncForBatch)|RemittanceService\.(create|authorize|recordOutcome|allocate|submit|reconcile)|RemittancePostingService\.|PayrollSalarySlipDispatchOrchestrator\.|PayrollSalarySlipDispatchService\.(processOneRecipient|startDispatch))'
        if(-not $active){return}
        if((Get-Date) -ge $deadline){throw 'Attendance, payroll or remittance work is still active after ten minutes. No restart performed; retry after it completes.'}
        Write-Host 'Attendance, payroll or remittance work is active; waiting before deployment...'
        Start-Sleep -Seconds 10
    } while($true)
}
Check-Manifest $payload (Join-Path $payload 'manifest.json')
$allowedReportClasses=@('in/gov/jci/hrms/service/pdf/SalarySlipJasperReportService.class','in/gov/jci/hrms/service/PayrollRegionalSummaryReportService.class')
# Windows PowerShell 5.1 emits the JSON array as one pipeline item. Assign it
# first, then enumerate it so Count and the allow-list behave identically in 5.1/7.
$decodedReportManifest=ConvertFrom-Json -InputObject (Get-Content -LiteralPath (Join-Path $payload 'manifest.json') -Raw)
$reportManifest=@($decodedReportManifest)
if($reportManifest.Count -ne 2 -or @(Compare-Object ($allowedReportClasses | Sort-Object) ($reportManifest.path | Sort-Object)).Count -ne 0) {
    throw 'This release must contain only the salary-slip and regional-summary DA/TA/Special-Charge report classes. No changes made.'
}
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
$backup=Join-Path $root ('backups/salary-arrear-mapping-'+(Get-Date -Format 'yyyyMMdd-HHmmss-fff'))
New-Item -ItemType Directory -Path $backup | Out-Null
$original=Join-Path $backup 'backend-original.jar'
$staged=Join-Path $backup 'backend-patched.jar'
$originalHash=(Get-FileHash -LiteralPath $liveJar -Algorithm SHA256).Hash
Copy-Item -LiteralPath $liveJar -Destination $original
Copy-Item -LiteralPath $liveJar -Destination $staged
$archive=[IO.Compression.ZipFile]::Open($staged,[IO.Compression.ZipArchiveMode]::Update)
try {
    foreach($expected in (Get-Content -LiteralPath (Join-Path $payload 'baseline-manifest.json') -Raw | ConvertFrom-Json)) {
        $installedEntry=$archive.GetEntry('BOOT-INF/classes/'+$expected.path)
        if(-not $installedEntry){throw "Installed report missing: $($expected.path). No restart performed."}
        $stream=$installedEntry.Open();$digest=[Security.Cryptography.SHA256]::Create()
        try {$installedHash=[BitConverter]::ToString($digest.ComputeHash($stream)).Replace('-','')}
        finally {$stream.Dispose();$digest.Dispose()}
        $patchHash=(Get-FileHash -LiteralPath (Join-Path $payload $expected.path) -Algorithm SHA256).Hash
        if($installedHash -ne $expected.sha256 -and $installedHash -ne $patchHash -and $installedHash -notin @($expected.compatible_sha256)){throw "Installed report changed: $($expected.path). No restart performed."}
    }
    foreach($entry in (Get-Content -LiteralPath (Join-Path $payload 'manifest.json') -Raw | ConvertFrom-Json)) {
        if(-not $archive.GetEntry('BOOT-INF/classes/'+$entry.path)){throw "Active backend lacks report class $($entry.path); no restart performed."}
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
try {
    Wait-AttendanceIdle
    $stopped=$true
    Stop-Service -Name $service
    (Get-Service $service).WaitForStatus('Stopped',[TimeSpan]::FromSeconds(45))
    Copy-Item -LiteralPath $staged -Destination $liveJar -Force
    Start-Service -Name $service
    Wait-Healthy
    Write-Host "SUCCESS: DA/TA arrears and Special/Charge Allowance report mapping deployed; backend UP. Backup: $backup"
    Write-Host 'Regenerate the October and November salary-slip previews and regional summaries. DA arrears use head 14; Transport Allowance includes head 10 plus head 24; SPL / CHG ALLOW. uses head 18. Existing CPF/JCPF mappings, saved salary amounts and payment status are unchanged. No database migrations were applied.'
} catch {
    $failure=$_
    if($stopped) {
        Stop-Service -Name $service -ErrorAction SilentlyContinue
        (Get-Service $service).WaitForStatus('Stopped',[TimeSpan]::FromSeconds(45))
        Copy-Item -LiteralPath $original -Destination $liveJar -Force
        Start-Service -Name $service
        Wait-Healthy
        Write-Warning "Previous release restored. Backup: $backup"
    }
    throw $failure
}

