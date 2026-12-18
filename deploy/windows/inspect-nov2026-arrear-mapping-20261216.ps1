[CmdletBinding()]
param([string]$EnvFile='E:/UAT Configuration/hrms-backend.env')
$ErrorActionPreference='Stop'
$previousPassword=$env:PGPASSWORD
try {
    $config=Get-ItemProperty 'HKLM:/SYSTEM/CurrentControlSet/Services/JciHrmsBackend/Parameters'
    $settings=@{}
    function Read-Settings($lines) {
        foreach($line in $lines){
            if($line -match '^\s*([^#=\s]+)=(.*)$'){$settings[$Matches[1]]=$Matches[2]}
        }
    }
    if(Test-Path -LiteralPath $EnvFile){Read-Settings (Get-Content -LiteralPath $EnvFile)}
    foreach($entry in @($config.AppEnvironmentExtra)){
        if($entry -like '@*'){Read-Settings (Get-Content -LiteralPath $entry.Substring(1))}
        else{Read-Settings @($entry)}
    }
    foreach($key in @('SPRING_DATASOURCE_URL','SPRING_DATASOURCE_USERNAME','SPRING_DATASOURCE_PASSWORD')){
        if(-not $settings[$key]){throw "Missing service configuration: $key"}
    }
    $dbUri=[uri]($settings['SPRING_DATASOURCE_URL'] -replace '^jdbc:','')
    if($dbUri.Host -notin @('localhost','127.0.0.1','::1')){throw 'Expected local UAT database.'}
    $dbPort=if($dbUri.Port -gt 0){$dbUri.Port}else{5432}
    $env:PGPASSWORD=$settings['SPRING_DATASOURCE_PASSWORD']
    $dbArgs=@('-X','-w','-v','ON_ERROR_STOP=1','-P','pager=off','-h',$dbUri.Host,'-p',"$dbPort",'-U',$settings['SPRING_DATASOURCE_USERNAME'],'-d',$dbUri.AbsolutePath.TrimStart('/'))
    & 'C:/Program Files/PostgreSQL/18/bin/psql.exe' @dbArgs -f (Join-Path $PSScriptRoot 'inspect-nov2026-arrear-mapping-20261216.sql')
    if($LASTEXITCODE -ne 0){throw 'Read-only arrear mapping inspection failed. No data was changed.'}
} finally {$env:PGPASSWORD=$previousPassword}
