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
    /** Account-security administration (V248): unlock a LOCKED account, or force-revoke a user's active session. */
    public static final String USER_UNLOCK = "USER_UNLOCK";
    public static final String EMPLOYEE_LOG_VIEW = "EMPLOYEE_LOG_VIEW";

    // Office-access scope enforcement (V270): replaces the flat hasHrDirectoryRole/
    // EMPLOYEE_RECORD_EDIT_ROLES role-membership checks with office-scope-aware permission grants.
    public static final String EMPLOYEE_DIRECTORY_VIEW   = "EMPLOYEE_DIRECTORY_VIEW";
    public static final String EMPLOYEE_RECORD_EDIT      = "EMPLOYEE_RECORD_EDIT";
    public static final String EMPLOYEE_PII_UNMASK_VIEW  = "EMPLOYEE_PII_UNMASK_VIEW";
    // Already seeded (V94) for HR_MAKER_BILL/HR_ADMIN_BILL; V270 adds HR_ADMIN/FIN_ADMIN_DISB to
    // match PayrollRegionalSummaryReportController's current flat admission set. Promoted from a
    // bare string literal in that controller's @PreAuthorize SpEL into a real constant here.
    public static final String PAYROLL_VIEW = "PAYROLL_VIEW";
    public static final String LEAVE_AUTHORITY_RULE_VIEW = "LEAVE_AUTHORITY_RULE_VIEW";
    public static final String SERVICE_BOOK_VIEW = "SERVICE_BOOK_VIEW";
    public static final String ATTENDANCE_LATE_CONDONATION_REQUEST = "ATTENDANCE_LATE_CONDONATION_REQUEST";
    public static final String ATTENDANCE_LATE_CONDONATION_VIEW = "ATTENDANCE_LATE_CONDONATION_VIEW";
    public static final String ATTENDANCE_LATE_CONDONATION_APPROVE = "ATTENDANCE_LATE_CONDONATION_APPROVE";
    public static final String ATTENDANCE_CL_PENALTY_REVERSE = "ATTENDANCE_CL_PENALTY_REVERSE";
    /** Office-specific attendance concession: HR_ADMIN at ALL_JCI scope only (V271). */
    public static final String ATTENDANCE_OFFICE_CONCESSION_MANAGE = "ATTENDANCE_OFFICE_CONCESSION_MANAGE";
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

    // LTC-1: LTC Policy & Eligibility Engine (V165)
    public static final String LTC_POLICY_VIEW      = "LTC_POLICY_VIEW";
    public static final String LTC_POLICY_SUBMIT    = "LTC_POLICY_SUBMIT";
    public static final String LTC_POLICY_APPROVE   = "LTC_POLICY_APPROVE";
    public static final String LTC_ELIGIBILITY_VIEW = "LTC_ELIGIBILITY_VIEW";

    // LTC-2 / LTC-6: Entitlement Ledger + Sanction Ledger (V170/V171)
    public static final String LTC_ENTITLEMENT_VIEW   = "LTC_ENTITLEMENT_VIEW";
    public static final String LTC_ENTITLEMENT_MANAGE = "LTC_ENTITLEMENT_MANAGE";
    public static final String LTC_SANCTION_VIEW      = "LTC_SANCTION_VIEW";
    public static final String LTC_SANCTION_CREATE    = "LTC_SANCTION_CREATE";

    // LTC-3 + LTC-5: Employee Portal + HR Scrutiny Workbench (V172)
    public static final String LTC_APPLICATION_SUBMIT    = "LTC_APPLICATION_SUBMIT";
    public static final String LTC_APPLICATION_VIEW      = "LTC_APPLICATION_VIEW";
    public static final String LTC_APPLICATION_SCRUTINIZE = "LTC_APPLICATION_SCRUTINIZE";
    public static final String LTC_APPLICATION_SANCTION  = "LTC_APPLICATION_SANCTION";

    // LTC-7 + LTC-8: Withdrawal/Cancellation + Post-Sanction Handoff (V173)
    public static final String LTC_APPLICATION_WITHDRAW         = "LTC_APPLICATION_WITHDRAW";
    public static final String LTC_APPLICATION_WITHDRAW_APPROVE = "LTC_APPLICATION_WITHDRAW_APPROVE";

    // LTC-9: Register, Reporting, Audit & Government Rule Administration (V174)
    public static final String LTC_REGISTER_VIEW                = "LTC_REGISTER_VIEW";
    public static final String LTC_REPORT_VIEW                  = "LTC_REPORT_VIEW";
    public static final String LTC_AUDIT_VIEW                   = "LTC_AUDIT_VIEW";
    public static final String LTC_GOVT_NOTIFICATION_SUBMIT     = "LTC_GOVT_NOTIFICATION_SUBMIT";
    public static final String LTC_GOVT_NOTIFICATION_APPROVE    = "LTC_GOVT_NOTIFICATION_APPROVE";

    // Basic Pay Management (V202): register/history is read-only and broader than batch control.
    public static final String BASIC_PAY_VIEW           = "BASIC_PAY_VIEW";
    public static final String BASIC_PAY_BATCH_MANAGE   = "BASIC_PAY_BATCH_MANAGE";

    // TA1: TA/DA & LTC Claims - employee portal (guided TA/DA claim, journey legs, overnight stays) (V209)
    public static final String TRAVEL_CLAIM_SUBMIT      = "TRAVEL_CLAIM_SUBMIT";

    // TA2: read-only TA/DA eligibility/calculation preview - HR Bill role, any employee's claim (V212).
    // The claimant's own preview reuses TRAVEL_CLAIM_SUBMIT (already ownership-scoped).
    public static final String TRAVEL_CLAIM_CALCULATION_VIEW = "TRAVEL_CLAIM_CALCULATION_VIEW";

    // TA4: HR Bill Receipt and Verification workspace (V217). Maker (HR_MAKER_BILL): VIEW/RECORD
    // only. Checker (HR_ADMIN_BILL/HR_ADMIN): all five.
    public static final String TRAVEL_CLAIM_PHYSICAL_RECEIPT_VIEW    = "TRAVEL_CLAIM_PHYSICAL_RECEIPT_VIEW";
    public static final String TRAVEL_CLAIM_PHYSICAL_RECEIPT_RECORD  = "TRAVEL_CLAIM_PHYSICAL_RECEIPT_RECORD";
    public static final String TRAVEL_CLAIM_PHYSICAL_RECEIPT_REVOKE  = "TRAVEL_CLAIM_PHYSICAL_RECEIPT_REVOKE";
    public static final String TRAVEL_CLAIM_PHYSICAL_RECEIPT_CONFIRM = "TRAVEL_CLAIM_PHYSICAL_RECEIPT_CONFIRM";
    public static final String TRAVEL_CLAIM_FORWARD_TO_FINANCE       = "TRAVEL_CLAIM_FORWARD_TO_FINANCE";

    // TA5: Finance Bill Examination, Approval, and Payment Recording workspace (V219). Granted to
    // the existing FIN_MAKER_DISB/FIN_ADMIN_DISB/FIN_ADMIN roles (no new role codes minted) - maker
    // (FIN_MAKER_DISB): VIEW/EXAMINE only. Checker (FIN_ADMIN_DISB/FIN_ADMIN): all four. Payment
    // preparation/approval/release/correction itself reuses the existing DISBURSEMENT_PREPARE/
    // DISBURSEMENT_AUTHORIZE/DISBURSEMENT_REVERSE permissions on ClaimSupplementaryBillController -
    // there is no separate TRAVEL_CLAIM_FINANCE_PAYMENT_* permission.
    public static final String TRAVEL_CLAIM_FINANCE_VIEW          = "TRAVEL_CLAIM_FINANCE_VIEW";
    public static final String TRAVEL_CLAIM_FINANCE_EXAMINE       = "TRAVEL_CLAIM_FINANCE_EXAMINE";
    public static final String TRAVEL_CLAIM_FINANCE_RETURN_TO_HR  = "TRAVEL_CLAIM_FINANCE_RETURN_TO_HR";
    public static final String TRAVEL_CLAIM_FINANCE_APPROVE       = "TRAVEL_CLAIM_FINANCE_APPROVE";

    // Biometric/device anti-spoofing gate feature (V237): review/approve authority restricted to
    // SYSTEM_ADMIN/HR_ADMIN only.
    public static final String DEVICE_REVIEW_VIEW        = "DEVICE_REVIEW_VIEW";
    public static final String DEVICE_REVIEW_APPROVE     = "DEVICE_REVIEW_APPROVE";
    public static final String BIOMETRIC_REVIEW_VIEW     = "BIOMETRIC_REVIEW_VIEW";
    public static final String BIOMETRIC_REVIEW_APPROVE  = "BIOMETRIC_REVIEW_APPROVE";

    // BAS Import Review & Reconciliation (V249). HR_ADMIN_PERS/HR_ADMIN_EST get VIEW+PREPARE only;
    // HR_ADMIN/SYSTEM_ADMIN get all three, including self-approval of their own prepared batch.
    public static final String BAS_IMPORT_VIEW     = "BAS_IMPORT_VIEW";
    public static final String BAS_IMPORT_PREPARE  = "BAS_IMPORT_PREPARE";
    public static final String BAS_IMPORT_APPROVE  = "BAS_IMPORT_APPROVE";

    // MED-1: Medical Bill Workspace - Policy & Rate Master Foundation (V253). Maker
    // (HR_ADMIN_PERS/HR_ADMIN_EST): VIEW+SUBMIT only. Checker (HR_ADMIN/SYSTEM_ADMIN): all three,
    // maker != checker enforced in MedicalRateMasterService. ELIGIBILITY_VIEW is the broadly
    // granted (role USER) employee self-service lookup, distinct from admin maintenance.
    public static final String MEDICAL_RATE_MASTER_VIEW      = "MEDICAL_RATE_MASTER_VIEW";
    public static final String MEDICAL_RATE_MASTER_SUBMIT    = "MEDICAL_RATE_MASTER_SUBMIT";
    public static final String MEDICAL_RATE_MASTER_APPROVE   = "MEDICAL_RATE_MASTER_APPROVE";
    public static final String MEDICAL_RATE_ELIGIBILITY_VIEW = "MEDICAL_RATE_ELIGIBILITY_VIEW";

    // MED-2: Medical Bill Workspace - Claims Portal Foundation (V254). SELF-scope, mirrors
    // TRAVEL_CLAIM_SUBMIT (V209): create/view/attach documents to only the caller's own claims.
    public static final String MEDICAL_CLAIM_SUBMIT = "MEDICAL_CLAIM_SUBMIT";

    // MED-5: Medical Bill Workspace - Bill Section Scrutiny & HR Approval (V257). Maker
    // (HR_MAKER_BILL): VIEW+RECORD only. Checker (HR_ADMIN_BILL/HR_ADMIN): all three.
    public static final String MEDICAL_CLAIM_BILL_SECTION_VIEW   = "MEDICAL_CLAIM_BILL_SECTION_VIEW";
    public static final String MEDICAL_CLAIM_BILL_SECTION_RECORD = "MEDICAL_CLAIM_BILL_SECTION_RECORD";
    public static final String MEDICAL_CLAIM_BILL_SECTION_DECIDE = "MEDICAL_CLAIM_BILL_SECTION_DECIDE";

    // MED-6: Medical Bill Workspace - Finance Examination & Sanction (V258). Maker
    // (FIN_MAKER_DISB): VIEW+EXAMINE only. Checker (FIN_ADMIN_DISB/FIN_ADMIN): all three.
    // VIEW is also granted read-only to HR_ADMIN_BILL/HR_ADMIN, mirroring TA5's TRAVEL_CLAIM_FINANCE_VIEW.
    public static final String MEDICAL_CLAIM_FINANCE_VIEW    = "MEDICAL_CLAIM_FINANCE_VIEW";
    public static final String MEDICAL_CLAIM_FINANCE_EXAMINE = "MEDICAL_CLAIM_FINANCE_EXAMINE";
    public static final String MEDICAL_CLAIM_FINANCE_DECIDE  = "MEDICAL_CLAIM_FINANCE_DECIDE";

    // CEA (Children Education Allowance) 7-tab workspace (V265). Replaces the broken
    // hasRole('FINANCE_ADMIN')/hasRole('HR_ADMIN') gates CeaClaimController used before this -
    // FINANCE_ADMIN was never a seeded role code. SELF-scope mirrors MEDICAL_CLAIM_SUBMIT/
    // TRAVEL_CLAIM_SUBMIT; HR/Finance VIEW+decide follow MEDICAL_CLAIM_BILL_SECTION_*/
    // MEDICAL_CLAIM_FINANCE_*'s maker(VIEW)/checker(VIEW+decide) split.
    public static final String CEA_CLAIM_SUBMIT      = "CEA_CLAIM_SUBMIT";
    public static final String CEA_CLAIM_VIEW        = "CEA_CLAIM_VIEW";
    public static final String CEA_HR_VIEW           = "CEA_HR_VIEW";
    public static final String CEA_HR_VERIFY         = "CEA_HR_VERIFY";
    public static final String CEA_FINANCE_VIEW      = "CEA_FINANCE_VIEW";
    public static final String CEA_FINANCE_SANCTION  = "CEA_FINANCE_SANCTION";
    public static final String CEA_REGISTER_VIEW     = "CEA_REGISTER_VIEW";

    // Payments & Remittance Workspace (V272) - reuses the existing FIN_MAKER_DISB/FIN_ADMIN_DISB/
    // FIN_ADMIN disbursement role codes (same architecture as TA5/MED-6/CEA/TDS Workspace), no new
    // roles minted. FIN_MAKER_DISB: VIEW+PREPARE only (maker). FIN_ADMIN_DISB: the full checker set,
    // including BANK_FILE_EXPORT. FIN_ADMIN: the same checker set EXCEPT PREPARE (not a maker) and
    // EXCEPT BANK_FILE_EXPORT (oversight role, not an operational disbursement one).
    public static final String REMITTANCE_VIEW                 = "REMITTANCE_VIEW";
    public static final String REMITTANCE_PREPARE               = "REMITTANCE_PREPARE";
    public static final String REMITTANCE_AUTHORIZE             = "REMITTANCE_AUTHORIZE";
    public static final String REMITTANCE_BANK_SUBMIT           = "REMITTANCE_BANK_SUBMIT";
    public static final String REMITTANCE_RECONCILE             = "REMITTANCE_RECONCILE";
    public static final String REMITTANCE_REVERSE               = "REMITTANCE_REVERSE";
    public static final String REMITTANCE_BANK_DETAIL_UNMASK    = "REMITTANCE_BANK_DETAIL_UNMASK";
    public static final String REMITTANCE_BANK_FILE_EXPORT      = "REMITTANCE_BANK_FILE_EXPORT";

    private RbacPermission() {
    }
}
