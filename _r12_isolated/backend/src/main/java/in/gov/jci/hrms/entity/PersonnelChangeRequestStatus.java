package in.gov.jci.hrms.entity;

/**
 * Shared status vocabulary for the PIMS Phase 2B-2 Qualification and Family
 * &amp; Nominee change requests (Bank Account reuses employee_bank_accounts'
 * own pre-existing BankAccountStatus instead, with its own optional
 * scrutiny step - see EmployeeBankAccountService). These two simpler
 * workflows go straight from PENDING to a single HR_ADMIN_PERS
 * (PERSONNEL_CHANGE_APPROVE) decision - no separate scrutiny sub-step,
 * unlike the Bank Account item the spec explicitly calls out for a
 * maker-then-checker flow.
 * <pre>
 *   PENDING -> APPROVED
 *   PENDING -> REJECTED
 *   PENDING -> WITHDRAWN
 * </pre>
 */
public enum PersonnelChangeRequestStatus {
    PENDING,
    APPROVED,
    REJECTED,
    WITHDRAWN
}
