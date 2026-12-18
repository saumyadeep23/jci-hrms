$ErrorActionPreference = 'Stop'
$previousPassword = $env:PGPASSWORD
try {
    $config = Get-ItemProperty 'HKLM:\SYSTEM\CurrentControlSet\Services\JciHrmsBackend\Parameters'
    $settings = @{}
    foreach ($entry in $config.AppEnvironmentExtra) {
        $parts = $entry -split '=', 2
        $settings[$parts[0]] = $parts[1]
    }
    foreach ($key in @('SPRING_DATASOURCE_URL','SPRING_DATASOURCE_USERNAME','SPRING_DATASOURCE_PASSWORD')) {
        if (-not $settings[$key]) { throw "Missing service configuration: $key" }
    }
    $dbUri = [uri]($settings['SPRING_DATASOURCE_URL'] -replace '^jdbc:', '')
    $env:PGPASSWORD = $settings['SPRING_DATASOURCE_PASSWORD']
    $psql = 'C:\Program Files\PostgreSQL\18\bin\psql.exe'
    $dbArgs = @('-X','-w','-v','ON_ERROR_STOP=1','-P','pager=off','-h',$dbUri.Host,'-p',"$($dbUri.Port)",'-U',$settings['SPRING_DATASOURCE_USERNAME'],'-d',$dbUri.AbsolutePath.TrimStart('/'))
    $snapshot = Join-Path $PSScriptRoot ('..\..\backups\leave-2824-before-' + (Get-Date -Format 'yyyyMMdd-HHmmss-fff') + '.csv')
    $query = "SELECT b.* FROM leave_balances b JOIN employees e ON e.id=b.employee_id JOIN leave_types t ON t.id=b.leave_type_id WHERE e.employee_code='2824' AND e.deleted_at IS NULL AND b.year=2026 AND t.code='CL' ORDER BY t.code"
    & $psql @dbArgs --csv -o $snapshot -c $query
    if ($LASTEXITCODE -ne 0) { throw 'Snapshot failed; no balances changed.' }
    Write-Host "Before-change snapshot: $snapshot"
    & $psql @dbArgs -f (Join-Path $PSScriptRoot 'correct-leave-2824-20261217.sql')
    if ($LASTEXITCODE -ne 0) { throw 'Correction or post-commit verification failed; inspect the database before retrying.' }
    Write-Host 'Completed. Review the available_days column above.'
}
finally {
    $env:PGPASSWORD = $previousPassword
}

