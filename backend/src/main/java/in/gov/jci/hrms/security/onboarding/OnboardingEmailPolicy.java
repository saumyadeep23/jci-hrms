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
        if (employee.isVerifiedExternalOfficialEmail(employee.getOfficialEmail()))
            return OfficialEmailValidator.normalize(employee.getOfficialEmail());
        if (OfficialEmailValidator.validate(employee.getOfficialEmail()) == OfficialEmailValidator.Result.VALID)
            return OfficialEmailValidator.normalize(employee.getOfficialEmail());
        return validPersonal(employee.getPersonalEmail()) ? OfficialEmailValidator.normalize(employee.getPersonalEmail()) : null;
    }
    public static boolean personalAccount(String username) {
        return OfficialEmailValidator.validate(username) != OfficialEmailValidator.Result.VALID;
    }
    public static boolean personalAccount(Employee employee, String username) {
        return personalAccount(username) && !employee.isVerifiedExternalOfficialEmail(username);
    }
    public static boolean validParentOfficial(String email) {
        if(email==null || !email.trim().matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) return false;
        String domain=email.trim().substring(email.trim().lastIndexOf('@')+1).toLowerCase(java.util.Locale.ROOT);
        return !java.util.Set.of("gmail.com","googlemail.com","yahoo.com","yahoo.co.in","outlook.com","hotmail.com","live.com","icloud.com","rediffmail.com","proton.me","protonmail.com").contains(domain);
    }
}
