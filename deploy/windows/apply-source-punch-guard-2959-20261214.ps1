#requires -RunAsAdministrator
[CmdletBinding()]
param([string]$DatabaseAdmin = 'postgres')
$ErrorActionPreference='Stop'
$root=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
$oldPg=$env:PGPASSWORD
$oldMigration=$env:HRMS_MIGRATION_PASSWORD
$password=$null
try {
    $service=Get-ItemProperty 'HKLM:\SYSTEM\CurrentControlSet\Services\JciHrmsBackend\Parameters'
    $settings=@{}
    foreach($entry in $service.AppEnvironmentExtra) {
        $parts=$entry -split '=',2
        if($parts.Length -eq 2){$settings[$parts[0]]=$parts[1]}
    }
    $uri=[uri]($settings['SPRING_DATASOURCE_URL'] -replace '^jdbc:','')
    if($uri.Host -notin @('localhost','127.0.0.1','::1')){throw 'Expected the local UAT database.'}
    $match=[regex]::Match($service.AppParameters,'(?i)(?:^|\s)-jar\s+(?:"([^"]+)"|(\S+))')
    if(-not $match.Success){throw 'Cannot identify the deployed backend JAR.'}
    $jar=if($match.Groups[1].Success){$match.Groups[1].Value}else{$match.Groups[2].Value}
    if(-not [IO.Path]::IsPathRooted($jar)){$jar=Join-Path $service.AppDirectory $jar}
    $java=$service.Application
    if(-not $java -or -not (Test-Path -LiteralPath $java)) {throw 'Configured Java executable is unavailable.'}
    $work=Join-Path $root ('backups/source-punch-guard-2959-'+(Get-Date -Format 'yyyyMMdd-HHmmss-fff'))
    $lib=Join-Path $work 'lib';$sql=Join-Path $work 'sql'
    New-Item -ItemType Directory -Path $work,$lib,$sql -Force | Out-Null
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $archive=[IO.Compression.ZipFile]::OpenRead($jar)
    try {
        foreach($entry in $archive.Entries){
            $target=$null
            if($entry.FullName -like 'BOOT-INF/lib/*.jar'){$target=Join-Path $lib $entry.Name}
            elseif($entry.FullName -like 'BOOT-INF/classes/db/migration/*.sql'){$target=Join-Path $sql $entry.Name}
            if($target){[IO.Compression.ZipFileExtensions]::ExtractToFile($entry,$target,$true)}
        }
    } finally {$archive.Dispose()}
    Copy-Item -LiteralPath (Join-Path $root 'backend/src/main/resources/db/migration/V293_1__audited_manual_leave_punch_removal.sql') -Destination $sql
    Copy-Item -LiteralPath (Join-Path $root 'backend/src/main/resources/db/migration/V293_2__audited_source_punch_2959_removal.sql') -Destination $sql
    $password=Read-Host "PostgreSQL password for $DatabaseAdmin (required once to update the protection function)" -AsSecureString
    $credential=New-Object System.Management.Automation.PSCredential($DatabaseAdmin,$password)
    $env:PGPASSWORD=$credential.GetNetworkCredential().Password
    $env:HRMS_MIGRATION_PASSWORD=$env:PGPASSWORD
    $psql='C:\Program Files\PostgreSQL\18\bin\psql.exe'
    $argsPg=@('-X','-w','-q','-v','ON_ERROR_STOP=1','-h',$uri.Host,'-p',"$($uri.Port)",'-U',$DatabaseAdmin,'-d',$uri.AbsolutePath.TrimStart('/'))
    $version=& $psql @argsPg -At -c "SELECT version FROM flyway_schema_history WHERE success AND version IS NOT NULL ORDER BY installed_rank DESC LIMIT 1"
    if($LASTEXITCODE -ne 0 -or "$version".Trim() -notin @('293.1','293.2')) {throw "Expected schema 293.1 or 293.2; detected $version. No migration performed."}
    $definition=& $psql @argsPg -At -c "SELECT pg_get_functiondef('public.mobile_punches_protect()'::regprocedure)"
    if($LASTEXITCODE -ne 0){throw 'Could not back up the current protection function.'}
    [IO.File]::WriteAllText((Join-Path $work 'function-before.sql'),($definition -join "`n"),(New-Object System.Text.UTF8Encoding($false)))
    & $java -cp (Join-Path $lib '*') (Join-Path $PSScriptRoot 'RunHrmsMigration.java') $settings['SPRING_DATASOURCE_URL'] $DatabaseAdmin $sql 293.2
    if($LASTEXITCODE -ne 0){throw 'Protection-function migration failed. No punches removed.'}
    $verified=& $psql @argsPg -At -c "SELECT position('SOURCE_LEAVE_OVERLAP' IN pg_get_functiondef('public.mobile_punches_protect()'::regprocedure)) > 0"
    if($LASTEXITCODE -ne 0 -or "$verified".Trim() -ne 't'){throw 'Protection-function verification failed.'}
    Write-Host "Protection migration V293.2 applied. Function backup: $work. No service restart required."
} finally {
    $env:PGPASSWORD=$oldPg;$env:HRMS_MIGRATION_PASSWORD=$oldMigration
    $credential=$null
    if($password){$password.Dispose()}
}
