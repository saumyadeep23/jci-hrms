#requires -RunAsAdministrator
[CmdletBinding()]
param([switch]$Deploy,[string]$BackupDbUser='postgres')
$ErrorActionPreference='Stop'
$projectRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
$payload=Join-Path $projectRoot 'backend/releases/remittance-payees-20261203'
$frontend=Join-Path $projectRoot 'frontend'
$release=Join-Path $frontend 'releases/remittance-payees-20261203'
$nodeExe='C:/Program Files/nodejs/node.exe'
if(-not(Test-Path -LiteralPath $nodeExe)){throw 'Installed Node executable is missing.'}
if((Get-Service MpsSvc).Status -ne 'Running'){throw 'Windows Firewall service must be running for an isolated build.'}
if(@(Get-NetFirewallProfile -PolicyStore ActiveStore | Where-Object {$_.Enabled.ToString() -ne 'True'}).Count -gt 0){throw 'All effective Windows Firewall profiles must be enabled; this script will not change global firewall settings.'}
foreach($item in (Get-Content (Join-Path $payload 'frontend-source-manifest.json') -Raw | ConvertFrom-Json)){
    if((Get-FileHash -LiteralPath (Join-Path $projectRoot $item.path) -Algorithm SHA256).Hash -ne $item.sha256){throw "Source changed since validation: $($item.path). Repackage before building."}
}
$runId=[Guid]::NewGuid().ToString('N')
$output=Join-Path $projectRoot ".tmp/remittance-payees-build-$runId"
$log=Join-Path $projectRoot ".tmp/remittance-payees-build-$runId.log"
$programs=@($nodeExe)+@(Get-ChildItem -LiteralPath (Join-Path $frontend 'node_modules') -Recurse -File -Filter '*.exe' | Select-Object -ExpandProperty FullName)
$rules=New-Object 'System.Collections.Generic.List[string]'
$oldNodeOptions=$env:NODE_OPTIONS
$completed=$false
$cleanupFailed=$false
try{
    foreach($program in ($programs | Sort-Object -Unique)){
        $name='JCI-HRMS-OFFLINE-'+[Guid]::NewGuid().ToString('N')
        New-NetFirewallRule -Name $name -DisplayName "JCI HRMS temporary offline build $runId" -Direction Outbound -Action Block -Program $program -Profile Any -Enabled True | Out-Null
        $rules.Add($name)
    }
    $env:NODE_OPTIONS='--require='+((Join-Path $PSScriptRoot 'deny-build-network.cjs').Replace('\','/'))
    Push-Location $frontend
    try{
        & $nodeExe (Join-Path $frontend 'node_modules/typescript/bin/tsc') -b *> $log
        if($LASTEXITCODE -ne 0){throw "Typecheck failed. See $log"}
        & $nodeExe (Join-Path $frontend 'node_modules/vite/bin/vite.js') build --outDir $output *>> $log
        if($LASTEXITCODE -ne 0){throw "Offline frontend build failed. See $log"}
    }finally{Pop-Location}
    $index=Get-Content -LiteralPath (Join-Path $output 'index.html') -Raw
    if(-not $index.Contains("frame-src 'self' blob:")){throw 'Supporting-document preview policy is missing from the build.'}
    if(-not(Test-Path -LiteralPath (Join-Path $output 'sw.js'))){throw 'PWA build did not finish.'}
    New-Item -ItemType Directory -Path $release -Force | Out-Null
    Get-ChildItem -LiteralPath $output -Force | ForEach-Object {Copy-Item -LiteralPath $_.FullName -Destination $release -Recurse -Force}
    @(Get-ChildItem -LiteralPath $output -Recurse -File | ForEach-Object {
        [pscustomobject]@{path=$_.FullName.Substring($output.Length+1).Replace('\','/');sha256=(Get-FileHash -LiteralPath $_.FullName -Algorithm SHA256).Hash}
    }) | ConvertTo-Json -Depth 4 | Set-Content -LiteralPath (Join-Path $payload 'frontend-manifest.json') -Encoding UTF8
    $completed=$true
}finally{
    $env:NODE_OPTIONS=$oldNodeOptions
    foreach($name in $rules){
        try{Remove-NetFirewallRule -Name $name -ErrorAction Stop}
        catch{$cleanupFailed=$true;Write-Warning "Could not remove temporary outbound block $name. Remove this named rule after checking the build."}
    }
}
if($cleanupFailed){throw 'Temporary firewall cleanup needs attention; application deployment was not started.'}
if($completed){
    Write-Host "SUCCESS: offline frontend build packaged. Log: $log"
    if($Deploy){& (Join-Path $PSScriptRoot 'deploy-remittance-payees.ps1') -BackupDbUser $BackupDbUser}
    else{Write-Host 'No application or database changes performed. Run deploy/windows/deploy-remittance-payees.ps1 as Administrator when ready to deploy.'}
}
