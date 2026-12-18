[CmdletBinding()]
param([switch]$Apply,[string]$EnvFile='E:/UAT Configuration/hrms-backend.env')
$ErrorActionPreference='Stop'
$root=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
$oldPassword=$env:PGPASSWORD
$oldTimeout=$env:PGCONNECT_TIMEOUT
try {
  foreach($file in (Get-Content -LiteralPath (Join-Path $PSScriptRoot 'cpf-anomalies-data-20261217.manifest.json') -Raw | ConvertFrom-Json)) {
    if((Get-FileHash -LiteralPath (Join-Path $PSScriptRoot $file.path) -Algorithm SHA256).Hash -ne $file.sha256){throw "Data package changed: $($file.path)"}
  }
  $config=Get-ItemProperty 'HKLM:/SYSTEM/CurrentControlSet/Services/JciHrmsBackend/Parameters'
  $settings=@{}
  function Read-Settings($lines) {foreach($line in $lines){if($line -match '^\s*([^#=\s]+)=(.*)$'){$settings[$Matches[1]]=$Matches[2]}}}
  if(Test-Path -LiteralPath $EnvFile){Read-Settings (Get-Content -LiteralPath $EnvFile)}
  foreach($line in @($config.AppEnvironmentExtra)) {
    if($line -like '@*'){Read-Settings (Get-Content -LiteralPath $line.Substring(1))}else{Read-Settings @($line)}
  }
  foreach($key in @('SPRING_DATASOURCE_URL','SPRING_DATASOURCE_USERNAME','SPRING_DATASOURCE_PASSWORD')) {
    if(-not $settings[$key]){throw "Missing configuration: $key"}
  }
  $uri=[uri]($settings.SPRING_DATASOURCE_URL -replace '^jdbc:','')
  if($uri.Host -notin @('localhost','127.0.0.1','::1')){throw 'Expected local UAT database.'}
  $port=if($uri.Port -gt 0){$uri.Port}else{5432}
  $env:PGPASSWORD=$settings.SPRING_DATASOURCE_PASSWORD;$env:PGCONNECT_TIMEOUT='5'
  $work=Join-Path $root ('backups/cpf-anomalies-'+(Get-Date -Format 'yyyyMMdd-HHmmss-fff'))
  New-Item -ItemType Directory -Path $work | Out-Null
  $dbArgs=@('-X','-w','-q','-v','ON_ERROR_STOP=1','-h',$uri.Host,'-p',"$port",'-U',$settings.SPRING_DATASOURCE_USERNAME,'-d',$uri.AbsolutePath.TrimStart('/'))
  $psql='C:/Program Files/PostgreSQL/18/bin/psql.exe'
  $backupQuery="SELECT jsonb_build_object('ledger',(SELECT jsonb_agg(to_jsonb(l)) FROM cpf_trust_member_ledger_entries l WHERE employee_id=(SELECT id FROM employees WHERE employee_code='2811')),'loan',(SELECT jsonb_agg(to_jsonb(l)) FROM cpf_loan_applications l WHERE employee_id=(SELECT id FROM employees WHERE employee_code='2811')),'application',(SELECT jsonb_agg(to_jsonb(a)) FROM cpf_application a WHERE employee_code='2811'));"
  & $psql @dbArgs -A -t -c $backupQuery | Set-Content -LiteralPath (Join-Path $work 'before.json') -Encoding UTF8
  if($LASTEXITCODE -ne 0){throw 'Before snapshot failed; nothing changed.'}
  $sql=Get-Content -LiteralPath (Join-Path $PSScriptRoot 'correct-cpf-2811-20261217.sql') -Raw
  $end=if($Apply){'COMMIT;'}else{'ROLLBACK;'}
  $sql=$sql.Replace('__TRANSACTION_END__',$end)
  $executed=Join-Path $work 'executed.sql';[IO.File]::WriteAllText($executed,$sql,(New-Object Text.UTF8Encoding($false)))
  $actor='CPF anomalies correction / '+[Security.Principal.WindowsIdentity]::GetCurrent().Name
  & $psql @dbArgs -P pager=off -v "actor=$actor" -f $executed | Tee-Object -FilePath (Join-Path $work 'correction-result.txt')
  if($LASTEXITCODE -ne 0){throw "Correction failed; transaction rolled back. Review $work"}
  & $psql @dbArgs --csv -f (Join-Path $PSScriptRoot 'audit-cpf-interest-all-members-20261217.sql') |
    Set-Content -LiteralPath (Join-Path $work 'all-members-interest-and-recovery.csv') -Encoding UTF8
  if($LASTEXITCODE -ne 0){throw "Interest audit failed. Correction transaction ended with $end Review $work"}
  if(Select-String -LiteralPath (Join-Path $work 'all-members-interest-and-recovery.csv') -Pattern 'ERROR_' -Quiet){
    throw "Interest audit found missing rates or salary contribution mismatches. Correction transaction ended with $end Review $work"
  }
  if($Apply){Write-Host "COMMITTED: payment date and running balances corrected. All-member interest audit: $work"}
  else{Write-Host "PREVIEW ONLY: date/balance changes rolled back. Audit reflects unchanged database. Results: $work"}
}finally{$env:PGPASSWORD=$oldPassword;$env:PGCONNECT_TIMEOUT=$oldTimeout}
