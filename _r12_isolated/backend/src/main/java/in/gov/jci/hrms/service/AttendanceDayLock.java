package in.gov.jci.hrms.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDate;

/**
 * Serialises the derivation of ONE employee-day. Two simultaneous punches (or a punch racing a period preparation) would otherwise evaluate the same day concurrently: both
 * read the evidence committed so far and both try to create the day's row - one fails on the unique key and the other may have missed the later punch. The transaction-scoped
 * advisory lock makes the second evaluation wait, then read ALL committed evidence, so the daily result always reflects every committed punch. Released at commit/rollback.
 * Lock order: this lock is always taken BEFORE the shared payroll-period lock (AttendanceCorrectionService), and the exclusive period lock never waits for a day lock.
 */
@Component
public class AttendanceDayLock {

    public static final int NAMESPACE = 121;

    private final JdbcTemplate jdbc;

    public AttendanceDayLock(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void lock(Long employeeId, LocalDate date) {
        int key = (int) (employeeId * 31L + date.toEpochDay());
        jdbc.query("SELECT pg_advisory_xact_lock(?, ?)", rs -> { }, NAMESPACE, key);
    }
}
