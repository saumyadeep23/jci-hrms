package in.gov.jci.hrms.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * A Date-of-Joining change never silently rewrites posted credits.
 *  - initial credit NOT yet posted: nothing to do - the initialization simply uses the corrected DOJ;
 *  - initial credit posted and the entitlement is unchanged: nothing to do;
 *  - initial credit posted and the entitlement WOULD change: a controlled correction requirement is raised (visible to HR, audited). The posted ledger rows are immutable and are not touched;
 *    compensating entries belong to a reviewed correction act (documented gap: there is no automated resolution workflow yet).
 */
@Service
public class LeaveCreditCorrectionService {

    private final JdbcTemplate jdbc;
    private final LeaveAccrualAuditService audit;

    public LeaveCreditCorrectionService(JdbcTemplate jdbc, LeaveAccrualAuditService audit) {
        this.jdbc = jdbc;
        this.audit = audit;
    }

    public void onDateOfJoiningChanged(Long employeeId, LocalDate previous, LocalDate corrected) {
        if (previous == null || corrected == null || previous.equals(corrected)) {
            return;
        }
        Map<String, BigDecimal> posted = new LinkedHashMap<>();
        jdbc.query("SELECT t.code, p.period_key, p.credit_days FROM leave_credit_postings p JOIN leave_types t ON t.id = p.leave_type_id WHERE p.employee_id = ? AND p.event_type = 'INITIAL_JOINING_CREDIT' "
                + "ORDER BY t.code", rs -> { posted.put(rs.getString(1) + "|" + rs.getString(2), rs.getBigDecimal(3)); }, employeeId);
        if (posted.isEmpty()) {
            return;
        }
        Map<String, BigDecimal> expected = LeaveInitialCreditService.initialEntitlements(corrected);
        boolean differs = !expected.keySet().equals(posted.keySet())
                || expected.entrySet().stream().anyMatch(e -> e.getValue().compareTo(posted.get(e.getKey())) != 0);
        if (!differs) {
            return;
        }
        jdbc.update("INSERT INTO leave_credit_correction_requirements(employee_id, previous_doj, corrected_doj, posted_credits, expected_credits) VALUES (?,?,?,?,?) ON CONFLICT (employee_id, corrected_doj) DO NOTHING",
                employeeId, java.sql.Date.valueOf(previous), java.sql.Date.valueOf(corrected), text(posted), text(expected));
        audit.record("DOJ_CORRECTION_REQUIRED", employeeId, "LEAVE_CREDIT", null, "PENDING", "DOJ " + previous + " -> " + corrected + "; posted " + text(posted) + "; expected " + text(expected));
    }

    private static String text(Map<String, BigDecimal> credits) {
        List<String> parts = credits.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue().stripTrailingZeros().toPlainString()).collect(Collectors.toList());
        String joined = String.join(", ", parts);
        return joined.length() <= 300 ? joined : joined.substring(0, 300);
    }
}
