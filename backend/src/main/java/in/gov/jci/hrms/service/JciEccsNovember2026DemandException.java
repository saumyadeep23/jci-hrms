package in.gov.jci.hrms.service;

import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import java.util.Map;

/** User-authorised, single-use November 2026 UAT exception. Consumption survives demand withdrawal. */
@Service
public class JciEccsNovember2026DemandException {
    public static final String REFERENCE = "JCIECCS-DEMAND-2026-11-ONCE";
    private final JdbcTemplate jdbc;
    public JciEccsNovember2026DemandException(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public boolean applies(int year, int month) { return year == 2026 && month == 11; }

    public void lock(int year, int month) {
        if (!applies(year, month)) throw new BusinessRuleViolationException("The one-time demand exception applies only to November 2026");
        jdbc.query("SELECT pg_advisory_xact_lock(?, ?)", rs -> { }, 87326, 202611);
    }

    public void validateUnusedAndUnrun() {
        if (Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM jcieccs_lifecycle_event WHERE event_type = 'NOV2026_EXCEPTION_USED' AND reference_id = ?)", Boolean.class, REFERENCE))) {
            throw new BusinessRuleViolationException("The one-time November 2026 JCIECCS demand exception has already been used");
        }
        // Payroll calculation claims and computation also lock the batch row. Keep that lock until
        // demand creation commits, so calculation cannot start while this exception is being used.
        var batches = jdbc.queryForList("SELECT id, batch_no, status, historical_import_id, run_version, payment_status, hr_finalized_at, finance_approved_at, disbursed_at FROM payroll_batches WHERE sal_year = 2026 AND sal_month = 11 FOR UPDATE");
        for (Map<String, Object> batch : batches) {
            boolean verifiedHistoricalBatch = numberIs(batch.get("id"), 2402)
                    && "HIST-2026-11".equals(batch.get("batch_no"))
                    && numberIs(batch.get("historical_import_id"), 4)
                    && numberIs(batch.get("run_version"), 1)
                    && "CALCULATED".equals(batch.get("status"))
                    && "PENDING".equals(batch.get("payment_status"))
                    && batch.get("hr_finalized_at") == null && batch.get("finance_approved_at") == null
                    && batch.get("disbursed_at") == null;
            if (!"DRAFT".equals(batch.get("status")) && !verifiedHistoricalBatch)
                throw new BusinessRuleViolationException("November 2026 payroll has already progressed; the demand exception cannot be used");
            if (Boolean.TRUE.equals(jdbc.queryForObject(
                    "SELECT EXISTS (SELECT 1 FROM payroll_batch_calculation_attempts WHERE payroll_batch_id = ?)", Boolean.class, batch.get("id"))))
                throw new BusinessRuleViolationException("November 2026 payroll calculation has already been initiated; the demand exception cannot be used");
        }
        if (Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM jcieccs_collection_batch b JOIN hrms_payroll_cycle c ON c.id = b.cycle_id WHERE c.cycle_code = '2026-11' OR b.payroll_run_id = '2402')", Boolean.class)))
            throw new BusinessRuleViolationException("A November 2026 JCIECCS collection snapshot already exists; the exception cannot create a second demand");
    }

    private static boolean numberIs(Object value, long expected) {
        return value instanceof Number number && number.longValue() == expected;
    }
}
