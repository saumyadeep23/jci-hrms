#requires -RunAsAdministrator
[CmdletBinding()]
param([switch]$Apply)
$ErrorActionPreference='Stop'
$dataScript=Join-Path $PSScriptRoot 'resolve-cpf-anomalies-20261217.ps1'
$deployScript=Join-Path $PSScriptRoot 'deploy-cpf-anomalies-20261217.ps1'
& $dataScript
if(-not $Apply){Write-Host 'Preview complete. No live changes. Run this script with -Apply to correct data and deploy.';return}
& $dataScript -Apply
& $deployScript
Write-Host 'CPF data correction and release completed. Refresh the passbook and review the all-member interest CSV in the backup folder printed above.'
