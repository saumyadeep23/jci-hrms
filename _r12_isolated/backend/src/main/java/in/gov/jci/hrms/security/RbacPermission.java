package in.gov.jci.hrms.security;

/** Permission codes referenced directly from Java code (subset of the full catalogue seeded by V94). */
public final class RbacPermission {

    public static final String USER_VIEW = "USER_VIEW";
    public static final String USER_PROVISION = "USER_PROVISION";
    public static final String USER_INVITE = "USER_INVITE";
    public static final String USER_INVITE_RESEND = "USER_INVITE_RESEND";
    public static final String USER_INVITE_REVOKE = "USER_INVITE_REVOKE";
    public static final String USER_ROLE_ASSIGN = "USER_ROLE_ASSIGN";
    public static final String USER_PASSWORD_RESET = "USER_PASSWORD_RESET";
    public static final String EMPLOYEE_LOG_VIEW = "EMPLOYEE_LOG_VIEW";
    public static final String LEAVE_AUTHORITY_RULE_VIEW = "LEAVE_AUTHORITY_RULE_VIEW";
    public static final String SERVICE_BOOK_VIEW = "SERVICE_BOOK_VIEW";
    public static final String ATTENDANCE_LATE_CONDONATION_REQUEST = "ATTENDANCE_LATE_CONDONATION_REQUEST";
    public static final String ATTENDANCE_LATE_CONDONATION_VIEW = "ATTENDANCE_LATE_CONDONATION_VIEW";
    public static final String ATTENDANCE_LATE_CONDONATION_APPROVE = "ATTENDANCE_LATE_CONDONATION_APPROVE";
    public static final String ATTENDANCE_CL_PENALTY_REVERSE = "ATTENDANCE_CL_PENALTY_REVERSE";
    public static final String CPF_SANCTION = "CPF_SANCTION";
    public static final String CPF_DISBURSE = "CPF_DISBURSE";
    public static final String PERSONAL_FILE_CONFIG_VIEW = "PERSONAL_FILE_CONFIG_VIEW";
    public static final String PERSONAL_FILE_DOCUMENT_TYPE_ADMIN = "PERSONAL_FILE_DOCUMENT_TYPE_ADMIN";
    public static final String PERSONAL_FILE_VISIBILITY_ADMIN = "PERSONAL_FILE_VISIBILITY_ADMIN";
    public static final String PERSONAL_FILE_RETENTION_ADMIN = "PERSONAL_FILE_RETENTION_ADMIN";
    public static final String PERSONAL_FILE_VIEW = "PERSONAL_FILE_VIEW";
    public static final String PERSONAL_FILE_UPLOAD = "PERSONAL_FILE_UPLOAD";
    public static final String PERSONAL_FILE_VERIFY = "PERSONAL_FILE_VERIFY";
    public static final String PERSONAL_FILE_HOLD_ADMIN = "PERSONAL_FILE_HOLD_ADMIN";
    public static final String PERSONAL_FILE_DISPOSITION_REQUEST = "PERSONAL_FILE_DISPOSITION_REQUEST";
    public static final String PERSONAL_FILE_PURGE_APPROVE = "PERSONAL_FILE_PURGE_APPROVE";
    public static final String PERSONAL_FILE_PURGE_EXECUTE = "PERSONAL_FILE_PURGE_EXECUTE";

    // POST-03: P7 post-management permissions added by V141
    public static final String POST_MASTER_VIEW        = "POST_MASTER_VIEW";
    public static final String POST_REQUEST_VIEW       = "POST_REQUEST_VIEW";
    public static final String POST_REQUEST_SUBMIT     = "POST_REQUEST_SUBMIT";
    public static final String POST_REQUEST_WITHDRAW   = "POST_REQUEST_WITHDRAW";
    public static final String POST_REQUEST_APPROVE    = "POST_REQUEST_APPROVE";
    public static final String POST_FREEZE             = "POST_FREEZE";
    public static final String POST_UNFREEZE           = "POST_UNFREEZE";
    public static final String POST_AUDIT_VIEW         = "POST_AUDIT_VIEW";
    public static final String POST_REPORT_VIEW        = "POST_REPORT_VIEW";
    public static final String RECRUITMENT_REQUISITION_VIEW = "RECRUITMENT_REQUISITION_VIEW";
    public static final String RECRUITMENT_REQUISITION_CREATE = "RECRUITMENT_REQUISITION_CREATE";
    public static final String RECRUITMENT_REQUISITION_APPROVE = "RECRUITMENT_REQUISITION_APPROVE";
    public static final String RECRUITMENT_APPOINTMENT_CREATE = "RECRUITMENT_APPOINTMENT_CREATE";
    public static final String RECRUITMENT_JOIN_EXECUTE = "RECRUITMENT_JOIN_EXECUTE";
    // POST_MASTER_MAINTAIN is deliberately absent: no role receives it; direct writes
    // are fail-closed, enforcing the maker-checker workflow.

    private RbacPermission() {
    }
}
