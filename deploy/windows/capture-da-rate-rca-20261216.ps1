$ErrorActionPreference = 'Stop'
$repoRoot = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..\..'))
$javaBin = 'C:\Program Files\Java\jdk-21.0.12.1\bin'
$listener = Get-NetTCPConnection -LocalPort 8080 -State Listen | Select-Object -First 1
if (-not $listener) { throw 'No backend is listening on port 8080.' }
$backendProcessId = $listener.OwningProcess
$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$captureBase = Join-Path $repoRoot "logs\da-rate-rca-$stamp"
$settingsFile = "$captureBase.jfc"
$recordingFile = "$captureBase.jfr"
$textFile = "$captureBase.txt"
$recordingName = "DA_RATE_RCA_$stamp"

& "$javaBin\jfr.exe" configure --input none --output $settingsFile '+jdk.JavaExceptionThrow#enabled=true' '+jdk.JavaExceptionThrow#stackTrace=true' '+jdk.JavaErrorThrow#enabled=true' '+jdk.JavaErrorThrow#stackTrace=true'
if ($LASTEXITCODE -ne 0) { throw 'Could not create exception recording settings.' }

& "$javaBin\jcmd.exe" $backendProcessId JFR.start "name=$recordingName" "settings=$settingsFile" duration=120s
if ($LASTEXITCODE -ne 0) { throw 'Could not attach to the backend. Run PowerShell as Administrator.' }

try {
    Write-Host ''
    Write-Host 'Refresh the DA Rate Manager now and reproduce the Internal Server Error.' -ForegroundColor Yellow
    Write-Host 'Return here immediately after the error appears (within two minutes).'
    Read-Host 'Press Enter after reproducing the error' | Out-Null
    & "$javaBin\jcmd.exe" $backendProcessId JFR.dump "name=$recordingName" "filename=$recordingFile"
    if ($LASTEXITCODE -ne 0) { throw 'Could not dump the recording; it may have expired. Run this script again.' }
} finally {
    & "$javaBin\jcmd.exe" $backendProcessId JFR.stop "name=$recordingName"
}

& "$javaBin\jfr.exe" print --events 'jdk.JavaExceptionThrow,jdk.JavaErrorThrow' --stack-depth 40 $recordingFile | Out-File -LiteralPath $textFile -Encoding utf8
if ($LASTEXITCODE -ne 0) { throw 'Could not render the exception recording.' }
Write-Host ''
Write-Host "Exception report: $textFile" -ForegroundColor Green
Write-Host 'Share this text report for the RCA. No application restart or database change was performed.'
Get-Content -LiteralPath $textFile | Select-String -Pattern 'DaRate|PSQLException|IncorrectResultSize|IllegalArgumentException|UnexpectedRollbackException|ConversionFailedException|DateTimeParseException|MethodArgumentTypeMismatchException' -Context 4,22 | Select-Object -First 12
