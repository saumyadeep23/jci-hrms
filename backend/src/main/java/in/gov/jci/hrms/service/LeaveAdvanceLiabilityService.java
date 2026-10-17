package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.LeaveApplication;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * Leave Not Due is Half Pay Leave taken in advance (Policy 4.2.5(a)(vii)): it creates a liability that is settled against the HPL the employee earns
 * afterwards. The liability, and every settlement, is an immutable row: creation is idempotent per application, a settlement is idempotent per source.
 */
@Service
public class LeaveAdvanceLiabilityService {
    private final JdbcTemplate jdbc;

    public LeaveAdvanceLiabilityService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    /** @return true when the liability was created by this call (false = it already existed: a retry never double-books). */
    @Transactional
    public boolean recordOnSanction(LeaveApplication application) {
        return jdbc.update("INSERT INTO leave_advance_liabilities (application_id, employee_id, days) VALUES (?, ?, ?) ON CONFLICT (application_id) DO NOTHING",
                application.getId(), application.getEmployee().getId(), application.getTotalDays()) == 1;
    }

    /** Cancels the outstanding liability with its application; once any part has been settled against HPL the reversal is not supported (fail safe). */
    @Transactional
    public void cancel(LeaveApplication application) {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT id, settled_days, status FROM leave_advance_liabilities WHERE application_id = ? FOR UPDATE", application.getId());
        if (rows.isEmpty()) return;
        Map<String, Object> row = rows.get(0);
        if (((BigDecimal) row.get("settled_days")).signum() > 0) {
            throw new BusinessRuleViolationException("LND_CANCELLATION_AFTER_SETTLEMENT_NOT_SUPPORTED: part of this Leave Not Due has already been settled against HPL credited later; a controlled HPL correction is required");
        }
        jdbc.update("UPDATE leave_advance_liabilities SET status = 'CANCELLED', closed_at = now() WHERE id = ? AND status = 'OUTSTANDING'", row.get("id"));
    }

    /** Applies HPL about to be credited to the oldest outstanding liabilities; returns the days that were absorbed (the credit is reduced by exactly that). */
    @Transactional
    public BigDecimal settleAgainstCredit(Long employeeId, BigDecimal credit, String sourceRef) {
        BigDecimal remainingCredit = credit, settled = BigDecimal.ZERO;
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT id, days, settled_days FROM leave_advance_liabilities WHERE employee_id = ? AND status = 'OUTSTANDING' ORDER BY id FOR UPDATE", employeeId);
        for (Map<String, Object> row : rows) {
            if (remainingCredit.signum() <= 0) break;
            BigDecimal open = ((BigDecimal) row.get("days")).subtract((BigDecimal) row.get("settled_days"));
            BigDecimal take = open.min(remainingCredit);
            if (jdbc.update("INSERT INTO leave_advance_settlements (liability_id, days, source_ref) VALUES (?, ?, ?) ON CONFLICT (liability_id, source_ref) DO NOTHING", row.get("id"), take, sourceRef) == 0) continue;
            jdbc.update("UPDATE leave_advance_liabilities SET settled_days = settled_days + ?, status = CASE WHEN settled_days + ? >= days THEN 'SETTLED' ELSE status END, closed_at = CASE WHEN settled_days + ? >= days THEN now() ELSE closed_at END WHERE id = ?",
                    take, take, take, row.get("id"));
            settled = settled.add(take); remainingCredit = remainingCredit.subtract(take);
        }
        return settled;
    }

    public record OutstandingLnd(Long liabilityId, Long applicationId, BigDecimal outstandingDays) { }

    /**
     * Separation / NDC guard: every outstanding Leave Not Due liability of the employee is recorded against the exit request as a recovery requirement
     * (PAYROLL_INTEGRATION_PENDING) - the liability itself is never erased or rewritten, no salary is touched, and no recovery amount is invented. Idempotent.
     * @return the outstanding liabilities the exit must surface (empty when there are none)
     */
    @Transactional
    public List<OutstandingLnd> flagForSeparation(Long employeeId, Long exitRequestId) {
        List<OutstandingLnd> out = jdbc.query("SELECT id, application_id, days - settled_days FROM leave_advance_liabilities WHERE employee_id = ? AND status = 'OUTSTANDING' ORDER BY id",
                (rs, n) -> new OutstandingLnd(rs.getLong(1), rs.getLong(2), rs.getBigDecimal(3)), employeeId);
        for (OutstandingLnd l : out) {
            jdbc.update("INSERT INTO leave_advance_recovery_requirements (liability_id, exit_request_id, outstanding_days) VALUES (?, ?, ?) ON CONFLICT (liability_id, exit_request_id) DO NOTHING", l.liabilityId(), exitRequestId, l.outstandingDays());
        }
        return out;
    }

    public List<Map<String, Object>> recoveryRequirements(Long exitRequestId) {
        return jdbc.queryForList("SELECT liability_id, outstanding_days, status FROM leave_advance_recovery_requirements WHERE exit_request_id = ? ORDER BY id", exitRequestId);
    }

    public BigDecimal outstanding(Long employeeId) {
        return jdbc.queryForObject("SELECT COALESCE(SUM(days - settled_days), 0) FROM leave_advance_liabilities WHERE employee_id = ? AND status = 'OUTSTANDING'", BigDecimal.class, employeeId);
    }
}
