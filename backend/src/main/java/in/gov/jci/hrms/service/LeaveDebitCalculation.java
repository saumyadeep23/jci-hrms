package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.LeaveApplication;
import java.math.BigDecimal;

/** Shared accounting target for reservation, sanction and read-only reviewer projections. */
final class LeaveDebitCalculation {
    private LeaveDebitCalculation() {}
    record Target(String code, BigDecimal amount) {}
    static boolean balanceBearing(LeaveApplication app) { return app.getAccountingMode() == null || "BALANCE".equals(app.getAccountingMode()); }
    static Target target(LeaveApplication app) {
        return "COMMUTED".equals(app.getLeaveType().getCode())
                ? new Target("HPL", app.getTotalDays().multiply(BigDecimal.valueOf(2)))
                : new Target(app.getLeaveType().getCode(), app.getTotalDays());
    }
}
