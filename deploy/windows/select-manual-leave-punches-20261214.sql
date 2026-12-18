-- Only correction IDs observed in the 14-Dec inspection; never infer manual
-- provenance from BAS_IMPORT alone. The half-day case (correction 9710) is excluded.
WITH inspected AS (
    SELECT unnest(ARRAY[
        1343,1344,1341,1342,894,895,8676,8677,8565,8566,8414,8415,
        8292,8293,8277,8239,8240,8175,8176,8157,8158,7903,7904,
        7181,7182,11541,11542,11387,11388,10891,10892,10885,10886,
        10658,10659,10240,10241,10109,10110,9977,9978,9975,9976,
        9841,9842,9839,9840,9791,9792,9711,9712,9708,9709,9706,9707,9657,9658
    ]::bigint[]) AS correction_id
), matched AS (
    SELECT p.id AS punch_id, p.employee_id, p.attendance_date,
           e.employee_code, c.id AS correction_id, l.id AS leave_id,
           l.status AS leave_status, to_jsonb(p) AS punch_before,
           to_jsonb(c) AS correction_before, to_jsonb(l) AS leave_before
    FROM inspected i
    JOIN bas_row_corrections c ON c.id = i.correction_id
    JOIN bas_staged_rows s ON s.id = c.staged_row_id
    JOIN employees e ON e.id = s.employee_id
    JOIN mobile_punches p ON p.employee_id = s.employee_id
        AND p.attendance_date = s.attendance_date
        AND p.bas_import_batch_id = s.batch_id
        AND p.source = 'BAS_IMPORT' AND p.review_status <> 'REJECTED'
        AND p.punch_time = c.corrected_value
        AND p.punch_type = CASE c.correction_type
            WHEN 'ADD_MISSING_IN' THEN 'IN' WHEN 'ADD_MISSING_OUT' THEN 'OUT' END
    JOIN leave_applications l ON l.employee_id = p.employee_id
        AND p.attendance_date BETWEEN l.start_date AND l.end_date
        AND l.deleted_at IS NULL AND l.status IN ('APPROVED','PENDING_APPROVAL')
        AND l.leave_session = 'FULL_DAY'
    WHERE c.original_value IS NULL
      AND NOT EXISTS (
          SELECT 1 FROM bas_row_corrections newer
          WHERE newer.staged_row_id = c.staged_row_id
            AND (newer.created_at, newer.id) > (c.created_at, c.id)
            AND CASE WHEN newer.correction_type IN ('ADD_MISSING_IN','OVERRIDE_IN')
                     THEN 'IN' ELSE 'OUT' END = p.punch_type
      )
)
SELECT DISTINCT ON (punch_id) * FROM matched
ORDER BY punch_id, correction_id DESC, leave_id
