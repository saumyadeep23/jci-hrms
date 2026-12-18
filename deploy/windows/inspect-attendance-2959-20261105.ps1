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
    $query = @"
BEGIN READ ONLY;
SELECT p.id,p.source,p.review_status,p.rejection_code,p.punch_type,
 p.punch_time AT TIME ZONE 'Asia/Kolkata' AS punch_time_ist,p.bas_import_batch_id
FROM mobile_punches p JOIN employees e ON e.id=p.employee_id
WHERE e.employee_code='2959' AND COALESCE(p.attendance_date,(p.punch_time AT TIME ZONE 'Asia/Kolkata')::date)=DATE '2026-11-05'
ORDER BY p.punch_time,p.id;
SELECT l.id,l.status,l.start_date,l.end_date,l.leave_session,l.total_days
FROM leave_applications l JOIN employees e ON e.id=l.employee_id
WHERE e.employee_code='2959' AND DATE '2026-11-05' BETWEEN l.start_date AND l.end_date AND l.deleted_at IS NULL;
SELECT s.id AS staged_row_id,s.batch_id,s.source_row_number,s.proposed_in_time,s.proposed_out_time,
 s.has_manual_correction,c.id AS correction_id,c.correction_type,c.original_value,c.corrected_value,c.reason
FROM bas_staged_rows s JOIN employees e ON e.id=s.employee_id
LEFT JOIN bas_row_corrections c ON c.staged_row_id=s.id
WHERE e.employee_code='2959' AND s.attendance_date=DATE '2026-11-05'
ORDER BY s.batch_id,c.id;
SELECT to_jsonb(d) AS saved_attendance FROM daily_attendance d JOIN employees e ON e.id=d.employee_id
WHERE e.employee_code='2959' AND d.attendance_date=DATE '2026-11-05';
COMMIT;
"@
    & $psql @dbArgs -c $query
    if ($LASTEXITCODE -ne 0) { throw 'Inspection failed. No records changed.' }
    Write-Host 'Read-only inspection completed for 2959 / 05-11-2026. No records changed.'
}
finally {
    $env:PGPASSWORD = $previousPassword
}