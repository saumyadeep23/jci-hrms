package in.gov.jci.hrms.service;

import in.gov.jci.hrms.exception.FieldErrorDetail;
import in.gov.jci.hrms.exception.FieldValidationException;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * The single name rule for Employee Onboarding and Edit Employee (mirrored, with the same messages, by the frontend's
 * {@code lib/employeeOptions.ts}):
 * <ul>
 *   <li>Leading/trailing whitespace is trimmed and runs of internal whitespace collapse to one space, BEFORE validation.</li>
 *   <li>First name is mandatory; middle and last names are optional (blank = absent, stored as NULL).</li>
 *   <li>Every supplied part contains Unicode letters (with their combining marks) and single internal spaces only -
 *       digits, hyphens, dots, apostrophes and every other symbol are rejected.</li>
 *   <li>On EDIT, only the parts the user actually changed are held to the rule, so a legacy record whose stored name predates
 *       the rule never blocks an unrelated edit.</li>
 * </ul>
 */
public final class PersonNameRules {

    /** Letters (and the combining marks that belong to them in Indic and other scripts), words separated by exactly one space. */
    private static final Pattern NAME = Pattern.compile("^[\\p{L}\\p{M}]+(?: [\\p{L}\\p{M}]+)*$");
    private static final Pattern WHITESPACE_RUN = Pattern.compile("\\s+");

    public static final String INVALID_MESSAGE =
            "may contain letters and single spaces only (no digits, hyphens, dots, apostrophes or other symbols)";

    private PersonNameRules() {
    }

    /** Trim, collapse internal whitespace; blank becomes null. */
    public static String normalise(String value) {
        if (value == null) return null;
        String trimmed = WHITESPACE_RUN.matcher(value.trim()).replaceAll(" ");
        return trimmed.isEmpty() ? null : trimmed;
    }

    public static boolean isValidPart(String normalised) {
        return normalised != null && NAME.matcher(normalised).matches();
    }

    /** Create / onboarding finalisation: every supplied part is checked. Field names are prefixed with {@code fieldPrefix} (e.g. "personal."). */
    public static List<FieldErrorDetail> errorsForCreate(String fieldPrefix, String first, String middle, String last) {
        return errors(fieldPrefix, first, middle, last, null, null, null);
    }

    /** Edit: a part is only checked if it differs (after normalisation) from the stored value. */
    public static List<FieldErrorDetail> errorsForUpdate(String fieldPrefix, String first, String middle, String last,
                                                          String storedFirst, String storedMiddle, String storedLast) {
        return errors(fieldPrefix, first, middle, last,
                normalise(storedFirst), normalise(storedMiddle), normalise(storedLast));
    }

    public static void assertValidForCreate(String first, String middle, String last) {
        throwIfAny(errorsForCreate("", first, middle, last));
    }

    public static void assertValidForUpdate(String first, String middle, String last,
                                            String storedFirst, String storedMiddle, String storedLast) {
        throwIfAny(errorsForUpdate("", first, middle, last, storedFirst, storedMiddle, storedLast));
    }

    private static void throwIfAny(List<FieldErrorDetail> errors) {
        if (!errors.isEmpty()) throw new FieldValidationException(errors);
    }

    private static List<FieldErrorDetail> errors(String prefix, String first, String middle, String last,
                                                 String storedFirst, String storedMiddle, String storedLast) {
        boolean update = storedFirst != null || storedMiddle != null || storedLast != null;
        List<FieldErrorDetail> errors = new ArrayList<>();
        String f = normalise(first), m = normalise(middle), l = normalise(last);

        if (f == null) {
            errors.add(new FieldErrorDetail(prefix + "firstName", "First name is required."));
        } else if (!(update && Objects.equals(f, storedFirst)) && !isValidPart(f)) {
            errors.add(new FieldErrorDetail(prefix + "firstName", "First name " + INVALID_MESSAGE + "."));
        }
        if (m != null && !(update && Objects.equals(m, storedMiddle)) && !isValidPart(m)) {
            errors.add(new FieldErrorDetail(prefix + "middleName", "Middle name " + INVALID_MESSAGE + "."));
        }
        if (l != null && !(update && Objects.equals(l, storedLast)) && !isValidPart(l)) {
            errors.add(new FieldErrorDetail(prefix + "lastName", "Last name " + INVALID_MESSAGE + "."));
        }
        return errors;
    }
}
