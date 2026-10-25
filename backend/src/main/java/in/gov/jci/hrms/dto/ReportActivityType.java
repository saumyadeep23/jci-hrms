package in.gov.jci.hrms.dto;

/** report_activity_log.report_type string constants - deliberately a plain String column (no DB CHECK), not a Java enum backing it, so a future report type never needs a migration to be logged. These constants just give callers compile-time symbols instead of repeating literals. */
public final class ReportActivityType {

    public static final String SALARY_SLIP_SINGLE = "SALARY_SLIP_SINGLE";
    public static final String SALARY_SLIP_BULK_DISPATCH = "SALARY_SLIP_BULK_DISPATCH";
    public static final String SALARY_REGISTER_EXPORT = "SALARY_REGISTER_EXPORT";
    public static final String STATUTORY_REPORT = "STATUTORY_REPORT";

    private ReportActivityType() {
    }
}
