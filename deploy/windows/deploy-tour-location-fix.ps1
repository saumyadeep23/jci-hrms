#requires -RunAsAdministrator
[CmdletBinding()]
param([string]$HealthUri = 'http://127.0.0.1:8080/actuator/health')
$ErrorActionPreference = 'Stop'
$projectRoot = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
$serviceName = 'JciHrmsBackend'
$payload = Join-Path $projectRoot 'backend/releases/tour-location-fix/TravelClaimTourLocationService.class'
$expectedHash = '2FC6119F0F3EB42B86A98A65C402C86AE1B4842DCCFA1A0953410D9A27C5042C'
if ((Get-FileHash -LiteralPath $payload -Algorithm SHA256).Hash -ne $expectedHash) {
    throw 'Fix payload checksum mismatch. No deployment performed.'
}
$settings = Get-ItemProperty "HKLM:/SYSTEM/CurrentControlSet/Services/$serviceName/Parameters"
$match = [regex]::Match($settings.AppParameters, '(?i)(?:^|\s)-jar\s+(?:"([^"]+)"|(\S+))')
if (-not $match.Success) { throw 'Cannot identify the configured backend JAR.' }
$jarArgument = if ($match.Groups[1].Success) { $match.Groups[1].Value } else { $match.Groups[2].Value }
$liveJar = if ([IO.Path]::IsPathRooted($jarArgument)) { $jarArgument } else { Join-Path $settings.AppDirectory $jarArgument }
$liveJar = [IO.Path]::GetFullPath($liveJar)
$allowedRoot = [IO.Path]::GetFullPath((Join-Path $projectRoot 'backend')) + [IO.Path]::DirectorySeparatorChar
if (-not $liveJar.StartsWith($allowedRoot, [StringComparison]::OrdinalIgnoreCase)) {
    throw "Configured JAR is outside the expected backend directory: $liveJar"
}
$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$backupDir = Join-Path $projectRoot "backups/tour-location-fix-$stamp"
New-Item -ItemType Directory -Path $backupDir | Out-Null
$backupJar = Join-Path $backupDir 'backend-original.jar'
$stagedJar = Join-Path $backupDir 'backend-patched.jar'
$originalHash = (Get-FileHash -LiteralPath $liveJar -Algorithm SHA256).Hash
Copy-Item -LiteralPath $liveJar -Destination $backupJar
Copy-Item -LiteralPath $liveJar -Destination $stagedJar
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem
$entryName = 'BOOT-INF/classes/in/gov/jci/hrms/service/TravelClaimTourLocationService.class'
$archive = [IO.Compression.ZipFile]::Open($stagedJar, [IO.Compression.ZipArchiveMode]::Update)
try {
    $entry = $archive.GetEntry($entryName)
    if ($null -eq $entry) { throw 'Expected service class is missing from the configured JAR.' }
    $entry.Delete()
    [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($archive, $payload, $entryName) | Out-Null
} finally { $archive.Dispose() }
if ((Get-FileHash -LiteralPath $liveJar -Algorithm SHA256).Hash -ne $originalHash) {
    throw 'Running JAR changed during staging. No service changes performed.'
}
Write-Host "Deploying tour-location fix to $liveJar. Backup: $backupJar"
$stopped = $false
try {
    Stop-Service -Name $serviceName -ErrorAction Stop
    $stopped = $true
    (Get-Service $serviceName).WaitForStatus('Stopped', [TimeSpan]::FromSeconds(45))
    Copy-Item -LiteralPath $stagedJar -Destination $liveJar -Force
    Start-Service -Name $serviceName
    $healthy = $false
    for ($attempt = 0; $attempt -lt 60; $attempt++) {
        Start-Sleep -Seconds 3
        try {
            $health = Invoke-RestMethod -Uri $HealthUri -TimeoutSec 3
            if ($health.status -eq 'UP') { $healthy = $true; break }
        } catch { }
    }
    if (-not $healthy) { throw "Backend did not report UP at $HealthUri." }
    Write-Host 'Deployment succeeded. Backend health: UP. Refresh Travel Claims to verify tour locations.'
} catch {
    $failure = $_
    if ($stopped) {
        Stop-Service -Name $serviceName -ErrorAction SilentlyContinue
        (Get-Service $serviceName).WaitForStatus('Stopped', [TimeSpan]::FromSeconds(45))
        Copy-Item -LiteralPath $backupJar -Destination $liveJar -Force
        Start-Service -Name $serviceName
        Write-Warning 'Original backend JAR restored and service restarted.'
    }
    throw $failure
}
