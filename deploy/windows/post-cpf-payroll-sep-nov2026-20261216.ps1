[CmdletBinding()]
param([switch]$PreviewOnly,[string]$EnvFile='E:/UAT Configuration/hrms-backend.env')
$ErrorActionPreference='Stop'
$root=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
$oldPassword=$env:PGPASSWORD
$oldTimeout=$env:PGCONNECT_TIMEOUT
try {
    $prefix='post-cpf-payroll-sep-nov2026-20261216'
    $manifest=ConvertFrom-Json -InputObject ([IO.File]::ReadAllText((Join-Path $PSScriptRoot ($prefix+'.manifest.json'))))
    foreach($file in $manifest.files) {
        $path=Join-Path $root $file.path
        if(-not (Test-Path -LiteralPath $path) -or (Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash -ne $file.sha256) {
            throw "Posting package or inspection changed: $($file.path). No changes performed."
        }
    }
    $planText=[IO.File]::ReadAllText((Join-Path $PSScriptRoot ($prefix+'.plan.json')))
    $plan=ConvertFrom-Json -InputObject $planText
    $snapshotText=[IO.File]::ReadAllText((Join-Path $root $plan.snapshotFile))
    $snapshotHash=(Get-FileHash -LiteralPath (Join-Path $root $plan.snapshotFile) -Algorithm SHA256).Hash
    if($plan.version -ne 1 -or $snapshotHash -ne $plan.snapshotSha256) {throw 'Posting plan does not match inspected data.'}
    $planHash=(Get-FileHash -LiteralPath (Join-Path $PSScriptRoot ($prefix+'.plan.json')) -Algorithm SHA256).Hash.ToLowerInvariant()
    $query=[IO.File]::ReadAllText((Join-Path $PSScriptRoot 'inspect-cpf-payroll-sep-nov2026-20261216.sql'))
    $query=$query.Substring($query.IndexOf('WITH batches AS')).Trim()
    $query=$query.Substring(0,$query.LastIndexOf('ROLLBACK;')).Trim().TrimEnd(';')
    function Sql-JsonLiteral([string]$text) {return "'"+$text.Replace("'","''")+"'"}
    $sql=[IO.File]::ReadAllText((Join-Path $PSScriptRoot ($prefix+'.sql')))
    $sql=$sql.Replace('__EXPECTED_SNAPSHOT__',(Sql-JsonLiteral $snapshotText)).Replace('__POSTING_PLAN__',(Sql-JsonLiteral $planText))
    $sql=$sql.Replace('__INSPECTION_QUERY__',$query)
    $transactionEnd=if($PreviewOnly) {'ROLLBACK;'} else {'COMMIT;'}
    $sql=$sql.Replace('__TRANSACTION_END__',$transactionEnd)
    $config=Get-ItemProperty 'HKLM:/SYSTEM/CurrentControlSet/Services/JciHrmsBackend/Parameters'
    $settings=@{}
    function Read-Settings($lines) {
        foreach($line in $lines) {if($line -match '^\s*([^#=\s]+)=(.*)$') {$settings[$Matches[1]]=$Matches[2]}}
    }
    if(Test-Path -LiteralPath $EnvFile) {Read-Settings (Get-Content -LiteralPath $EnvFile)}
    foreach($line in @($config.AppEnvironmentExtra)) {
        if($line -like '@*') {Read-Settings (Get-Content -LiteralPath $line.Substring(1))} else {Read-Settings @($line)}
    }
    foreach($key in @('SPRING_DATASOURCE_URL','SPRING_DATASOURCE_USERNAME','SPRING_DATASOURCE_PASSWORD')) {
        if(-not $settings[$key]) {throw "Missing service configuration: $key"}
    }
    $uri=[uri]($settings['SPRING_DATASOURCE_URL'] -replace '^jdbc:','')
    if($uri.Host -notin @('localhost','127.0.0.1','::1')) {throw 'Expected local UAT database.'}
    $port=if($uri.Port -gt 0) {$uri.Port} else {5432}
    $env:PGPASSWORD=$settings['SPRING_DATASOURCE_PASSWORD'];$env:PGCONNECT_TIMEOUT='5'
    $work=Join-Path $root ('backups/cpf-salary-posting-'+(Get-Date -Format 'yyyyMMdd-HHmmss-fff'))
    New-Item -ItemType Directory -Path $work | Out-Null
    Copy-Item -LiteralPath (Join-Path $root $plan.snapshotFile) -Destination (Join-Path $work 'before-inspection.json')
    Copy-Item -LiteralPath (Join-Path $PSScriptRoot ($prefix+'.plan.json')) -Destination (Join-Path $work 'posting-plan.json')
    $sqlPath=Join-Path $work 'executed.sql'
    [IO.File]::WriteAllText($sqlPath,$sql,(New-Object Text.UTF8Encoding($false)))
    $actor='CPF historical payroll posting / '+[Security.Principal.WindowsIdentity]::GetCurrent().Name
    $dbArgs=@('-X','-w','-q','-v','ON_ERROR_STOP=1','-P','pager=off','-h',$uri.Host,'-p',"$port",
        '-U',$settings['SPRING_DATASOURCE_USERNAME'],'-d',$uri.AbsolutePath.TrimStart('/'))
    & 'C:/Program Files/PostgreSQL/18/bin/psql.exe' @dbArgs -v "actor=$actor" -v "plan_hash=$planHash" -f $sqlPath |
        Tee-Object -FilePath (Join-Path $work 'result.txt')
    if($LASTEXITCODE -ne 0) {throw "CPF posting did not return success. Review the error and audit before retrying. Backup: $work"}
    if($PreviewOnly) {Write-Host "PREVIEW ONLY: postings and loan adjustments rolled back. Backup: $work";return}
    Write-Host "SUCCESS: September-November CPF receipts reconciled; loan accounts adjusted without repeating September recoveries. Backup: $work"
    Write-Host 'Four legacy exceptions are recorded in the audit: two unmapped interest receipts and two pre-existing negative loan snapshots.'
    Write-Host 'No new bank payment, loan disbursement, salary recalculation, payment-status change or email dispatch was performed.'
} finally {$env:PGPASSWORD=$oldPassword;$env:PGCONNECT_TIMEOUT=$oldTimeout}
