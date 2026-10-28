package in.gov.jci.hrms.security.onboarding;

import in.gov.jci.hrms.entity.Employee;

/** Shared address selection and personal-account access policy. */
public final class OnboardingEmailPolicy {
    private OnboardingEmailPolicy() {}
    public static boolean validPersonal(String email) {
        if (email == null || !email.trim().matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) return false;
        String domain = email.trim().substring(email.trim().lastIndexOf('@') + 1);
        return !domain.equalsIgnoreCase("jci.gov.in") && !domain.equalsIgnoreCase(OfficialEmailValidator.REQUIRED_DOMAIN);
    }
    public static String address(Employee employee) {
        if (OfficialEmailValidator.validate(employee.getOfficialEmail()) == OfficialEmailValidator.Result.VALID)
            return OfficialEmailValidator.normalize(employee.getOfficialEmail());
        return validPersonal(employee.getPersonalEmail()) ? OfficialEmailValidator.normalize(employee.getPersonalEmail()) : null;
    }
    public static boolean personalAccount(String username) {
        return OfficialEmailValidator.validate(username) != OfficialEmailValidator.Result.VALID;
    }
}
