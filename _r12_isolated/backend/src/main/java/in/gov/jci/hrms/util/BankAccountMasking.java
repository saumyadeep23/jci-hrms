package in.gov.jci.hrms.util;

/**
 * PIMS Phase 2B-2 (Spec Section 9/18) - "never expose full account number
 * unnecessarily in lists/logs... mask appropriately in ESS/request history
 * where existing UI conventions support it." Used only by the bank-change-
 * request QUEUE/history projections (BankAccountChangeRequestSummaryResponse) -
 * the single-request detail view an authorized HR reviewer opens to actually
 * verify a request still shows the full number (they need it to check
 * against the uploaded cancelled-cheque evidence), and an employee's own
 * account list (EmployeeBankAccountResponse) is unchanged/unmasked, same as
 * before this phase - masking only applies to the new broader-visibility
 * summary surface this phase introduces.
 */
public final class BankAccountMasking {

    private BankAccountMasking() {
    }

    /** "XXXXXX1234" - keeps only the last 4 characters; the whole value is masked if 4 or fewer characters long. */
    public static String maskAccountNumber(String accountNumber) {
        if (accountNumber == null) {
            return null;
        }
        int visible = 4;
        if (accountNumber.length() <= visible) {
            return "X".repeat(accountNumber.length());
        }
        return "X".repeat(accountNumber.length() - visible) + accountNumber.substring(accountNumber.length() - visible);
    }
}
