#requires -RunAsAdministrator
[CmdletBinding()]
param([string]$HealthUri = 'http://127.0.0.1:8080/actuator/health')
$ErrorActionPreference = 'Stop'
$root = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
$service = 'JciHrmsBackend'
$class = Join-Path $root 'backend/releases/cpf-authorization-20261211/in/gov/jci/hrms/controller/CpfApplicationController.class'
$expected = 'FC475DD5F8DF4DFE4A966AE9E0DBB870D59D32C2D78B3E70793B51F045FA0169'
if ((Get-FileHash -LiteralPath $class -Algorithm SHA256).Hash -ne $expected) { throw 'Controller checksum mismatch.' }
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem
function Wait-Healthy([int]$Attempts = 40) {
    $lastFailure = 'No health response received.'
    for ($i = 0; $i -lt $Attempts; $i++) {
        $response = $null
        $reader = $null
        try {
            $request = [System.Net.HttpWebRequest]::Create($HealthUri)
            # Local health probes must bypass workstation proxies and stale pooled connections.
            $request.Proxy = $null
            $request.KeepAlive = $false
            $request.Timeout = 3000
            $request.ReadWriteTimeout = 3000
            $response = $request.GetResponse()
            $reader = New-Object System.IO.StreamReader($response.GetResponseStream())
            $health = $reader.ReadToEnd() | ConvertFrom-Json
            if ($health.status -eq 'UP') { return }
            $lastFailure = "Health status: $($health.status)"
        } catch { $lastFailure = $_.Exception.Message }
        finally {
            if ($reader) { $reader.Dispose() }
            if ($response) { $response.Close() }
        }
        if ($i -lt ($Attempts - 1)) { Start-Sleep -Seconds 3 }
    }
    throw "Backend health check failed at $HealthUri. $lastFailure"
}
$svc = Get-Service -Name $service
if ($svc.Status -ne 'Running') { throw 'Expected running backend; no changes made.' }
try { Wait-Healthy -Attempts 5 } catch {
    Write-Warning 'Backend health is unreachable. Restarting the existing backend before deployment; no JAR changes made.'
    Restart-Service -Name $service
    (Get-Service $service).WaitForStatus('Running', [TimeSpan]::FromSeconds(45))
    Wait-Healthy
}
$settings = Get-ItemProperty "HKLM:/SYSTEM/CurrentControlSet/Services/$service/Parameters"
$match = [regex]::Match($settings.AppParameters, '(?i)(?:^|\s)-jar\s+(?:"([^"]+)"|(\S+))')
if (-not $match.Success) { throw 'Cannot identify active backend JAR.' }
$argument = if ($match.Groups[1].Success) { $match.Groups[1].Value } else { $match.Groups[2].Value }
$liveJar = if ([IO.Path]::IsPathRooted($argument)) { $argument } else { Join-Path $settings.AppDirectory $argument }
$liveJar = [IO.Path]::GetFullPath($liveJar)
if (-not $liveJar.StartsWith((Join-Path $root 'backend') + [IO.Path]::DirectorySeparatorChar, [StringComparison]::OrdinalIgnoreCase)) { throw 'Active JAR is outside project.' }
$backup = Join-Path $root ('backups/cpf-authorization-' + (Get-Date -Format 'yyyyMMdd-HHmmss-fff'))
New-Item -ItemType Directory -Path $backup | Out-Null
$original = Join-Path $backup 'backend-original.jar'
$staged = Join-Path $backup 'backend-patched.jar'
$originalHash = (Get-FileHash -LiteralPath $liveJar -Algorithm SHA256).Hash
Copy-Item -LiteralPath $liveJar -Destination $original
Copy-Item -LiteralPath $original -Destination $staged
$entryName = 'BOOT-INF/classes/in/gov/jci/hrms/controller/CpfApplicationController.class'
$archive = [IO.Compression.ZipFile]::Open($staged, [IO.Compression.ZipArchiveMode]::Update)
try {
    $entry = $archive.GetEntry($entryName)
    if (-not $entry) { throw 'Active JAR lacks CpfApplicationController.' }
    if (-not $archive.GetEntry('BOOT-INF/classes/in/gov/jci/hrms/security/RbacSecurity.class')) { throw 'Active JAR lacks RBAC evaluator.' }
    $entry.Delete()
    [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($archive, $class, $entryName) | Out-Null
} finally { $archive.Dispose() }
if ((Get-FileHash -LiteralPath $liveJar -Algorithm SHA256).Hash -ne $originalHash) { throw 'Active JAR changed during preparation.' }
$restartStarted = $false
try {
    $restartStarted = $true
    Stop-Service -Name $service
    (Get-Service $service).WaitForStatus('Stopped', [TimeSpan]::FromSeconds(45))
    Copy-Item -LiteralPath $staged -Destination $liveJar -Force
    Start-Service -Name $service
    Wait-Healthy
    Write-Host "SUCCESS: CPF eligibility/application authorization deployed; backend restarted and UP. Backup: $backup"
    Write-Host 'Retry Recalculate Eligibility in CPF Loan & Recovery Desk. No database migrations or frontend changes applied.'
} catch {
    $failure = $_
    if ($restartStarted) {
        Stop-Service -Name $service -ErrorAction SilentlyContinue
        (Get-Service $service).WaitForStatus('Stopped', [TimeSpan]::FromSeconds(45))
        Copy-Item -LiteralPath $original -Destination $liveJar -Force
        Start-Service -Name $service
        Wait-Healthy
        Write-Warning "Previous backend restored. Backup: $backup"
    }
    throw $failure
}
