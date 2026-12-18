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
SELECT source, review_status, count(*) AS punches FROM mobile_punches GROUP BY source, review_status ORDER BY source, review_status;
SELECT 'APPLIED_CORRECTION' AS category, e.employee_code, s.attendance_date,
 b.id AS batch_id, b.workflow_status, s.id AS staged_row_id,
 c.id AS correction_id, c.correction_type, l.id AS leave_id, l.status AS leave_status, l.leave_session,
 (SELECT count(*) FROM mobile_punches p WHERE p.employee_id=s.employee_id AND p.attendance_date=s.attendance_date
 AND p.bas_import_batch_id=s.batch_id AND p.source='BAS_IMPORT' AND p.review_status<>'REJECTED'
 AND p.punch_time=c.corrected_value
 AND p.punch_type=CASE WHEN c.correction_type IN ('ADD_MISSING_IN','OVERRIDE_IN') THEN 'IN' ELSE 'OUT' END) AS active_corrected_punches
FROM bas_row_corrections c JOIN bas_staged_rows s ON s.id=c.staged_row_id
JOIN bas_import_batches b ON b.id=s.batch_id JOIN employees e ON e.id=s.employee_id
JOIN leave_applications l ON l.employee_id=s.employee_id AND s.attendance_date BETWEEN l.start_date AND l.end_date
 AND l.deleted_at IS NULL AND l.status IN ('APPROVED','PENDING_APPROVAL')
ORDER BY s.attendance_date,e.employee_code,c.id;
SELECT 'PENDING_CLASSIFICATION' AS category, r.id AS row_id, e.employee_code,r.attendance_date,
 l.id AS leave_id,l.status AS leave_status,l.leave_session
FROM bas_import_rows r JOIN employees e ON e.id=r.employee_id
JOIN leave_applications l ON l.employee_id=r.employee_id AND r.attendance_date BETWEEN l.start_date AND l.end_date
 AND l.deleted_at IS NULL AND l.status IN ('APPROVED','PENDING_APPROVAL')
WHERE r.status='PENDING_CLASSIFICATION' ORDER BY r.attendance_date,e.employee_code;
COMMIT;
"@
    & $psql @dbArgs -c $query
    if ($LASTEXITCODE -ne 0) { throw 'Inspection failed. No records changed.' }
    Write-Host 'Read-only inspection completed. No records changed.'
}
finally {
    $env:PGPASSWORD = $previousPassword
}

