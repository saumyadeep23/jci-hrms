package in.gov.jci.hrms.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * The authoritative pre-calculation readiness checklist for the Employee Claims &amp; Bill
 * Workspace's "Payroll Readiness" page - every row carries an explicit {@link ReadinessStatus} so
 * the frontend can group Blocker/Warning/Ready/Not Applicable sections without re-deriving status
 * from which list an item happens to be in. {@code calculationAllowed} is true only when every item
 * resolves to a status other than BLOCKER - the one gate the "Proceed to Bill Preparation" action
 * itself checks.
 */
public record PayrollReadinessResponse(
        int cycleYear,
        int cycleMonth,
        List<ReadinessItem> items,
        boolean calculationAllowed
) {
    public enum ReadinessStatus {
        BLOCKER, WARNING, READY, NOT_APPLICABLE
    }

    /**
     * One checklist row. {@code category} groups rows for display (e.g. "Attendance", "Statutory
     * Rate Masters"); {@code detail} is the longer explanation shown under the row's {@code label},
     * so a user never has to guess why a row is in the state it's in.
     */
    public record ReadinessItem(String code, String category, ReadinessStatus status, String label, String detail,
                                 Integer affectedEmployeeCount, BigDecimal expectedTotal, String drillDownUrl) {
    }
}
