package in.gov.jci.hrms.util;

/**
 * VAPT remediation (RVAPT-H2/SEC-027): same convention as {@link BankAccountMasking} - keep only
 * the last 4 characters, mask the rest. Used for PAN by default in API responses to any viewer
 * other than the employee themselves or an HR_ADMIN/HR_ADMIN_PERS reviewer - see
 * RbacSecurity.mayViewUnmaskedEmployeePii.
 */
public final class PiiMasking {

    private PiiMasking() {
    }

    /** "XXXXXX1234F" - keeps only the last 4 characters; the whole value is masked if 4 or fewer characters long. */
    public static String maskKeepLast4(String value) {
        if (value == null) {
            return null;
        }
        int visible = 4;
        if (value.length() <= visible) {
            return "X".repeat(value.length());
        }
        return "X".repeat(value.length() - visible) + value.substring(value.length() - visible);
    }
}
