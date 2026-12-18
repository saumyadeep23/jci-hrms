#requires -RunAsAdministrator
[CmdletBinding()]
param()
$ErrorActionPreference = 'Stop'
$oldPassword = $env:PGPASSWORD
$headers = $null
$securePassword = $null
$committed = $false
try {
    $root = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
    $config = Get-ItemProperty 'HKLM:\SYSTEM\CurrentControlSet\Services\JciHrmsBackend\Parameters'
    $settings = @{}
    foreach ($entry in $config.AppEnvironmentExtra) {
        $parts = $entry -split '=', 2
        if ($parts.Length -eq 2) { $settings[$parts[0]] = $parts[1] }
    }
    foreach ($key in @('SPRING_DATASOURCE_URL','SPRING_DATASOURCE_USERNAME','SPRING_DATASOURCE_PASSWORD')) {
        if (-not $settings[$key]) { throw "Missing service configuration: $key" }
    }
    $dbUri = [uri]($settings['SPRING_DATASOURCE_URL'] -replace '^jdbc:', '')
    if ($dbUri.Host -notin @('localhost','127.0.0.1','::1')) { throw 'Expected the local UAT database.' }
    $env:PGPASSWORD = $settings['SPRING_DATASOURCE_PASSWORD']
    $psql = 'C:\Program Files\PostgreSQL\18\bin\psql.exe'
    $dbArgs = @('-X','-w','-q','-v','ON_ERROR_STOP=1','-P','pager=off','-h',$dbUri.Host,'-p',"$($dbUri.Port)",'-U',$settings['SPRING_DATASOURCE_USERNAME'],'-d',$dbUri.AbsolutePath.TrimStart('/'))
    function Query-Json([string]$Sql) {
        $raw = & $psql @dbArgs -At -c $Sql
        if ($LASTEXITCODE -ne 0) { throw 'Database query failed.' }
        return (($raw -join "`n") | ConvertFrom-Json)
    }
    $selection = (Get-Content (Join-Path $PSScriptRoot 'select-source-punch-2959-20261105.sql') -Raw).Trim().TrimEnd(';')
    $candidates = @(Query-Json "SELECT COALESCE(json_agg(c),'[]'::json) FROM ($selection) c")
    $recoveryQuery = "SELECT COALESCE(json_agg(x),'[]'::json) FROM (SELECT DISTINCT subject_employee_id AS employee_id,attendance_date FROM attendance_audit_events WHERE event_type='SOURCE_LEAVE_CLEANUP_20261214' AND reference_type='MOBILE_PUNCH' AND outcome_code='LEAVE_OVERLAP_REMOVED') x"
    $previous = @(Query-Json $recoveryQuery)
    if ($candidates.Count -eq 0 -and $previous.Count -eq 0) {
        Write-Host 'No active punches match the inspected full-day leave conflicts. No changes made.'
        return
    }
    $work = Join-Path $root ('backups/source-punch-2959-' + (Get-Date -Format 'yyyyMMdd-HHmmss-fff'))
    New-Item -ItemType Directory -Path $work -Force | Out-Null
    ConvertTo-Json -InputObject $candidates -Depth 30 | Set-Content (Join-Path $work 'punches-before.json') -Encoding UTF8
    $days = @(@($candidates) + @($previous) | Select-Object employee_id,attendance_date -Unique)
    $days | Export-Csv (Join-Path $work 'affected-days.csv') -NoTypeInformation
    $daysSql = ($days | ForEach-Object { '(' + [long]$_.employee_id + ",DATE '" + ([datetime]$_.attendance_date).ToString('yyyy-MM-dd') + "')" }) -join ','
    $dailyBefore = Query-Json "SELECT COALESCE(json_agg(d),'[]'::json) FROM daily_attendance d WHERE (employee_id,attendance_date) IN ($daysSql)"
    ConvertTo-Json -InputObject @($dailyBefore) -Depth 30 | Set-Content (Join-Path $work 'daily-before.json') -Encoding UTF8

    if ($candidates.Count -gt 0) {
        $guardReady = Query-Json "SELECT to_json(position('SOURCE_LEAVE_OVERLAP' IN pg_get_functiondef('public.mobile_punches_protect()'::regprocedure)) > 0)"
        if (-not $guardReady) {
            & (Join-Path $PSScriptRoot 'apply-source-punch-guard-2959-20261214.ps1')
            $guardReady = Query-Json "SELECT to_json(position('SOURCE_LEAVE_OVERLAP' IN pg_get_functiondef('public.mobile_punches_protect()'::regprocedure)) > 0)"
            if (-not $guardReady) { throw 'Leave-overlap protection rule is not installed. No punches changed.' }
        }
    }

    # Authenticate locally before any data change. The API enforces HR authority
    # for subsequent recalculation; no credential or session is written to disk.
    $api = 'http://127.0.0.1:8080'
    $health = Invoke-RestMethod "$api/actuator/health" -TimeoutSec 30
    if ($health.status -ne 'UP') { throw 'Backend is not healthy. No punches changed.' }
    $email = Read-Host 'HR_ADMIN login email (for attendance recalculation)'
    $securePassword = Read-Host 'HRMS password (hidden)' -AsSecureString
    $credential = New-Object System.Management.Automation.PSCredential($email,$securePassword)
    $body = @{email=$email;password=$credential.GetNetworkCredential().Password} | ConvertTo-Json -Compress
    try {
        $login = Invoke-WebRequest "$api/api/auth/login" -Method Post -ContentType 'application/json' -Body $body -UseBasicParsing -TimeoutSec 30
    } catch {
        if ($_.Exception.Response -and [int]$_.Exception.Response.StatusCode -eq 409) {
            throw 'HRMS already has an active session for this account. Sign out of HRMS in any open browser. If this is the session left by the earlier script attempt, allow at least two minutes without an HRMS session heartbeat, then rerun. No punches changed.'
        }
        throw
    } finally { $body=$null; $credential=$null }
    $cookie = [regex]::Match(($login.Headers['Set-Cookie'] -join ';'),'hrms_access_token=([^;,\s]+)')
    if (-not $cookie.Success) { throw 'Login did not return an HRMS session. No punches changed.' }
    $headers = @{Authorization='Bearer ' + $cookie.Groups[1].Value}
    $login=$null; $cookie=$null
    $me = Invoke-RestMethod "$api/api/auth/me" -Headers $headers -TimeoutSec 30
    if (-not (@($me.roles) | Where-Object { $_ -in @('HR_ADMIN','ROLE_HR_ADMIN') })) {
        throw 'An HR_ADMIN account is required. No punches changed.'
    }
    foreach ($emp in @($days.employee_id | Sort-Object -Unique)) {
        $sample = $days | Where-Object { $_.employee_id -eq $emp } | Select-Object -First 1
        $date = [datetime]$sample.attendance_date
        $null = Invoke-RestMethod "$api/api/attendance/aggregation/history?employeeId=$emp&year=$($date.Year)&month=$($date.Month)" -Headers $headers -TimeoutSec 30
    }
    if ($candidates.Count -gt 0) {
        $sql = @'
BEGIN;
SET LOCAL lock_timeout = '15s';
SET LOCAL statement_timeout = '120s';
-- Prevent leave decisions, correction edits, or punch writes racing selection.
LOCK TABLE mobile_punches,leave_applications,bas_row_corrections,bas_staged_rows IN SHARE ROW EXCLUSIVE MODE;
CREATE TEMP TABLE cleanup_candidates ON COMMIT DROP AS
'@ + "`n" + $selection + ";`n" + @'
-- Persist original evidence first; the protection function requires this audit
-- record in the same transaction before accepting the named rejection reason.
INSERT INTO attendance_audit_events
    (event_type,actor_type,actor_name,subject_employee_id,attendance_date,
     reference_type,reference_id,outcome_code,detail)
SELECT 'SOURCE_LEAVE_CLEANUP_20261214','USER',left(:'actor',150),employee_id,attendance_date,
       'MOBILE_PUNCH',punch_id::text,'LEAVE_OVERLAP_REMOVED',
       jsonb_build_object('reason','User authorised excluding BAS source IN punch 23172 on approved full-day leave',
           'employee_code',employee_code,'correction_id',correction_id,
           'leave_id',leave_id,'leave_status',leave_status,
           'punch_before',punch_before,'correction_before',correction_before,
           'leave_before',leave_before)::text
FROM cleanup_candidates;
UPDATE mobile_punches p
SET review_status='REJECTED', rejection_code='SOURCE_LEAVE_OVERLAP'
FROM cleanup_candidates c WHERE p.id=c.punch_id;
DO $$ BEGIN
    IF EXISTS (SELECT 1 FROM mobile_punches p JOIN cleanup_candidates c ON p.id=c.punch_id
               WHERE p.review_status <> 'REJECTED' OR p.rejection_code IS DISTINCT FROM 'SOURCE_LEAVE_OVERLAP') THEN
        RAISE EXCEPTION 'Post-change punch verification failed';
    END IF;
END $$;
SELECT count(*) AS punches_excluded FROM cleanup_candidates;
COMMIT;
'@
        $sqlPath = Join-Path $work 'correction.sql'
        # Windows PowerShell 5.1 adds a BOM with Set-Content -Encoding UTF8.
        # Write BOM-free UTF-8 so psql also works with a non-UTF8 client encoding.
        [IO.File]::WriteAllText($sqlPath, $sql, (New-Object System.Text.UTF8Encoding($false)))
        & $psql @dbArgs -v "actor=$($me.officialEmail)" -f $sqlPath
        if ($LASTEXITCODE -ne 0) { throw 'Correction transaction failed and was rolled back. No recalculation performed.' }
        $committed=$true
    }
    # Recover committed days from the append-only audit, including interrupted runs.
    $days = @(Query-Json $recoveryQuery)
    $results = @()
    $failed = @()
    foreach ($day in $days) {
        $date = ([datetime]$day.attendance_date).ToString('yyyy-MM-dd')
        try {
            $null = Invoke-RestMethod "$api/api/auth/session/heartbeat" -Method Post -Headers $headers -TimeoutSec 15
            $result = Invoke-RestMethod "$api/api/attendance/aggregation/evaluate-day?employeeId=$($day.employee_id)&date=$date" -Method Post -Headers $headers -TimeoutSec 60
            $results += [pscustomobject]@{employee_id=$day.employee_id;date=$date;status=$result.detailStatus;in_time=$result.inTime;out_time=$result.outTime;remarks=$result.remarks}
        } catch {
            $failed += [pscustomobject]@{employee_id=$day.employee_id;date=$date;error=$_.Exception.Message}
        }
    }
    $results | Export-Csv (Join-Path $work 'recalculated-days.csv') -NoTypeInformation
    $results | Format-Table employee_id,date,status,in_time,out_time -AutoSize
    if ($failed.Count) {
        $failed | Export-Csv (Join-Path $work 'recalculation-failures.csv') -NoTypeInformation
        throw "$($failed.Count) day(s) could not be recalculated. Punch changes are committed; rerun this script to retry those days. Backup: $work"
    }
    $savedDay = Query-Json "SELECT to_jsonb(d) FROM daily_attendance d WHERE employee_id=242 AND attendance_date=DATE '2026-11-05'"
    if ($savedDay.detail_status -ne 'ON_LEAVE' -or $savedDay.unresolved_reason) { throw 'Punch exclusion committed, but attendance still has an unresolved issue. Inspect before further changes.' }
    $remaining = @(Query-Json "SELECT COALESCE(json_agg(c),'[]'::json) FROM ($selection) c")
    if ($remaining.Count) { throw 'New matching active punches remain; inspect before further changes.' }
    Write-Host "Completed: source IN punch 23172 excluded for 2959 / 05-11-2026; $($days.Count) attendance days recalculated. Backup: $work"
    Write-Host 'Expected result: ON_LEAVE with no remaining PUNCH_ON_FULL_DAY_LEAVE conflict. Run the attendance period check again.'
} catch {
    if ($committed) { Write-Warning 'Punch exclusion has committed. Attendance recalculation may need a retry; rerunning this script is supported.' }
    throw
} finally {
    $env:PGPASSWORD=$oldPassword
    # Release only the session this script successfully acquired. The single-
    # session policy otherwise blocks a retry after a database or API failure.
    if ($headers) {
        try {
            $null = Invoke-RestMethod "$api/api/auth/logout" -Method Post -Headers $headers -TimeoutSec 15
        } catch { Write-Warning 'Could not close the script login session; allow the heartbeat grace period before retrying.' }
    }
    $headers=$null
    if ($securePassword) { $securePassword.Dispose() }
}
