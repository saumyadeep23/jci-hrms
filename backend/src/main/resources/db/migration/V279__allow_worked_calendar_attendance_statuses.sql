-- AttendanceAggregationService records valid physical attendance on a gazetted
-- holiday/week-off as WORKED_HOLIDAY or WORKED_WEEKOFF. V120 introduced those
-- statuses in the application but its database check constraint omitted them,
-- causing the otherwise valid calendar decision to fail at persistence time.
ALTER TABLE daily_attendance
    DROP CONSTRAINT IF EXISTS ck_daily_attendance_detail_status;

ALTER TABLE daily_attendance
    ADD CONSTRAINT ck_daily_attendance_detail_status CHECK (detail_status IS NULL OR detail_status IN (
        'PRESENT', 'GRACE_APPLIED', 'LATE_SHORT_HOURS', 'REQUIRES_REGULARIZATION', 'UNAUTHORIZED_LATE',
        'HALF_DAY_PRESENT', 'HALF_DAY_SHORT', 'HALF_DAY_ABSENT', 'ON_LEAVE', 'HOLIDAY', 'WEEKOFF',
        'WORKED_HOLIDAY', 'WORKED_WEEKOFF', 'ABSENT', 'IN_PROGRESS', 'ON_TOUR', 'MISSED_PUNCH'
    ));
