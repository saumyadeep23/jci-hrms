#requires -RunAsAdministrator
[CmdletBinding()]
param()
$ErrorActionPreference='Stop'
$root=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
$work=Join-Path $root ('backups/salary-pdf-timeout-'+(Get-Date -Format 'yyyyMMdd-HHmmss-fff'))
New-Item -ItemType Directory -Path $work | Out-Null
$listener=Get-NetTCPConnection -LocalPort 8080 -State Listen | Select-Object -First 1
if(-not $listener){throw 'Backend listener not found on port 8080.'}
$backendPid=$listener.OwningProcess
$jcmd='C:/Program Files/Java/jdk-21.0.12.1/bin/jcmd.exe'
Write-Host 'Click Download PDF in HRMS now. Collecting read-only backend thread samples...'
foreach($sample in 1..3){
  & $jcmd $backendPid Thread.print 2>&1 | Set-Content -LiteralPath (Join-Path $work ("threads-$sample.txt")) -Encoding UTF8
  if($LASTEXITCODE -ne 0){throw "Thread capture failed. Run in Administrator PowerShell. Files: $work"}
  if($sample -lt 3){Start-Sleep -Seconds 3}
}
$patterns='SalarySlipJasperReportService|EssPayrollController|JRVerticalFiller|JRPdfExporter|JasperFillManager|JasperExportManager|org.postgresql|HikariPool|java.awt|sun.font'
Get-ChildItem -LiteralPath $work -Filter 'threads-*.txt' | ForEach-Object {
  Select-String -LiteralPath $_.FullName -Pattern $patterns -Context 5,10
} | Out-String -Width 240 | Set-Content -LiteralPath (Join-Path $work 'salary-pdf-stacks.txt') -Encoding UTF8
Write-Host "Read-only capture complete: $work"
Write-Host 'Share salary-pdf-stacks.txt. Full thread samples are retained alongside it. No service restart or payroll change was performed.'
