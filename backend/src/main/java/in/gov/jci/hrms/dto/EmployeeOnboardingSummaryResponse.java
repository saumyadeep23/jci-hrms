package in.gov.jci.hrms.dto;

/** Read-only user-administration view of each employee's account-onboarding state. */
public record EmployeeOnboardingSummaryResponse(Long employeeId, Long userId, Long invitationId, String invitationStatus, String employeeCode, String employeeName,
                                                String designation, String officialEmail, String location,
                                                String onboardingStatus, String accountStatus, boolean onboarded, String personalEmail, boolean officialAccountEligible) {
    public EmployeeOnboardingSummaryResponse(Long employeeId, Long userId, Long invitationId, String invitationStatus, String employeeCode, String employeeName, String designation, String officialEmail, String location, String onboardingStatus, String accountStatus, boolean onboarded, String personalEmail) {
        this(employeeId,userId,invitationId,invitationStatus,employeeCode,employeeName,designation,officialEmail,location,onboardingStatus,accountStatus,onboarded,personalEmail,false);
    }
    public EmployeeOnboardingSummaryResponse(Long employeeId, Long userId, Long invitationId, String invitationStatus, String employeeCode, String employeeName, String designation, String officialEmail, String location, String onboardingStatus, String accountStatus, boolean onboarded) {
        this(employeeId, userId, invitationId, invitationStatus, employeeCode, employeeName, designation, officialEmail, location, onboardingStatus, accountStatus, onboarded, null);
    }
}
