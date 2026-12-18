#requires -RunAsAdministrator
[CmdletBinding()]
param([string]$HealthUri='http://127.0.0.1:8080/actuator/health')
$ErrorActionPreference='Stop'
$root=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
$payload=Join-Path $root 'backend/releases/jcieccs-nov2026-historical-exception'
$service='JciHrmsBackend'
$manifest=Get-Content -LiteralPath (Join-Path $payload 'manifest.json') -Raw | ConvertFrom-Json
foreach($item in $manifest){
    if((Get-FileHash -LiteralPath (Join-Path $payload $item.path) -Algorithm SHA256).Hash -ne $item.sha256){throw "Release checksum mismatch: $($item.path)"}
}
if((Get-Service $service).Status -ne 'Running'){throw 'Expected a running UAT backend; no changes made.'}
if((Invoke-RestMethod -Uri $HealthUri -TimeoutSec 20).status -ne 'UP'){throw 'Backend is unhealthy; no changes made.'}
$settings=Get-ItemProperty "HKLM:/SYSTEM/CurrentControlSet/Services/$service/Parameters"
$match=[regex]::Match($settings.AppParameters,'(?i)(?:^|\s)-jar\s+(?:"([^"]+)"|(\S+))')
if(-not $match.Success){throw 'Cannot identify the configured backend JAR.'}
$argument=if($match.Groups[1].Success){$match.Groups[1].Value}else{$match.Groups[2].Value}
$liveJar=if([IO.Path]::IsPathRooted($argument)){$argument}else{Join-Path $settings.AppDirectory $argument}
$liveJar=[IO.Path]::GetFullPath($liveJar)
if(-not $liveJar.StartsWith((Join-Path $root 'backend')+[IO.Path]::DirectorySeparatorChar,[StringComparison]::OrdinalIgnoreCase)){throw 'Configured backend is outside the project.'}
$backup=Join-Path $root ('backups/jcieccs-nov2026-historical-exception-'+(Get-Date -Format 'yyyyMMdd-HHmmss-fff'))
New-Item -ItemType Directory -Path $backup | Out-Null
$original=Join-Path $backup 'backend-original.jar'
$staged=Join-Path $backup 'backend-patched.jar'
$originalHash=(Get-FileHash -LiteralPath $liveJar -Algorithm SHA256).Hash
Copy-Item -LiteralPath $liveJar -Destination $original
Copy-Item -LiteralPath $liveJar -Destination $staged
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem
$archive=[IO.Compression.ZipFile]::Open($staged,[IO.Compression.ZipArchiveMode]::Update)
try{
    if(-not $archive.GetEntry('BOOT-INF/classes/in/gov/jci/hrms/service/JciEccsCollectionSnapshotService.class')){throw 'Expected JCIECCS service is absent from active release.'}
    foreach($item in $manifest){
        $entryName='BOOT-INF/classes/'+$item.path
        $entry=$archive.GetEntry($entryName)
        if($entry){$entry.Delete()}
        [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($archive,(Join-Path $payload $item.path),$entryName) | Out-Null
    }
}finally{$archive.Dispose()}
function Wait-Healthy {
    for($attempt=0;$attempt -lt 40;$attempt++){
        try{if((Invoke-RestMethod -Uri $HealthUri -TimeoutSec 3).status -eq 'UP'){return}}catch{}
        Start-Sleep -Seconds 3
    }
    throw 'Backend did not become healthy.'
}
if((Get-FileHash -LiteralPath $liveJar -Algorithm SHA256).Hash -ne $originalHash){throw 'Active JAR changed during preparation.'}
$stopped=$false
try{
    $stopped=$true
    Stop-Service $service
    (Get-Service $service).WaitForStatus('Stopped',[TimeSpan]::FromSeconds(45))
    Copy-Item -LiteralPath $staged -Destination $liveJar -Force
    Start-Service $service
    Wait-Healthy
    Write-Host "SUCCESS: one-time November 2026 JCIECCS demand exception for verified historical batch deployed; backend UP. Backup: $backup"
    Write-Host 'Refresh Monthly Demand Schedules, select November 2026, review the preview and submit once. Normal current-cycle policy remains in place.'
    Write-Host 'Exception is consumed only by successful submission and cannot be reused after withdrawal. No demand was automatically submitted. No database migration was applied.'
}catch{
    $failure=$_
    if($stopped){
        Stop-Service $service -ErrorAction SilentlyContinue
        (Get-Service $service).WaitForStatus('Stopped',[TimeSpan]::FromSeconds(45))
        Copy-Item -LiteralPath $original -Destination $liveJar -Force
        Start-Service $service
        Wait-Healthy
        Write-Warning "Previous backend restored. Backup: $backup"
    }
    throw $failure
}
