package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.PimsGovernanceRoute;
import in.gov.jci.hrms.entity.PimsVerificationDomain;

import java.util.List;
import java.util.Optional;

import static in.gov.jci.hrms.entity.PimsGovernanceRoute.*;
import static in.gov.jci.hrms.entity.PimsVerificationDomain.*;

/**
 * Post-verification governance route for every governed PIMS field/domain (P6 section 6). This is the single place that answers
 * "how may this value change once its baseline is verified?" - the frontend reads it, it never decides.
 *
 * <p>BCR: the FINAL field-by-field editability matrix is a JCI business decision. Entries whose route is already enforced by an existing
 * engine are marked {@code implemented = true}; the rest are {@code PROPOSED} defaults (fail-safe: REPORT_DISCREPANCY / WORKFLOW_CONTROLLED),
 * not final policy.
 */
public final class PimsFieldGovernanceCatalogue {

    public static final String MATRIX_STATUS = "PROVISIONAL_PENDING_JCI_CONFIRMATION";

    /** @param implemented the owning route/engine exists in the codebase today. @param serviceSignificant an approved change is a Service Book event (P7 boundary). */
    public record FieldRule(String fieldCode, PimsVerificationDomain domain, PimsGovernanceRoute route, String label,
                            boolean implemented, boolean serviceSignificant, String owner) {
    }

    private static final List<FieldRule> RULES = List.of(
            // Personal / Bio-data
            new FieldRule("personalEmail", PERSONAL_BIODATA, DIRECT_SELF_UPDATE, "Personal e-mail", true, false, "ContactSelfService"),
            new FieldRule("personalMobile", PERSONAL_BIODATA, DIRECT_SELF_UPDATE, "Personal mobile", true, false, "ContactSelfService"),
            new FieldRule("isEws", PERSONAL_BIODATA, RESTRICTED_CHANGE_REQUEST, "Economically Weaker Section (EWS)", true, false, "PersonalParticularsChangeRequest"),
            new FieldRule("exServicemen", PERSONAL_BIODATA, RESTRICTED_CHANGE_REQUEST, "Ex-servicemen status", true, false, "PersonalParticularsChangeRequest"),
            new FieldRule("disabilityParticulars", PERSONAL_BIODATA, RESTRICTED_CHANGE_REQUEST, "Disability particulars", true, false, "PersonalParticularsChangeRequest"),
            new FieldRule("religion", PERSONAL_BIODATA, CHANGE_REQUEST, "Religion", true, false, "PersonalParticularsChangeRequest"),
            new FieldRule("motherLanguage", PERSONAL_BIODATA, CHANGE_REQUEST, "Mother language", true, false, "PersonalParticularsChangeRequest"),
            new FieldRule("nationalMinorityClassification", PERSONAL_BIODATA, SYSTEM_CONTROLLED, "National minority classification (derived from religion)", true, false, "EmployeeService"),
            new FieldRule("employeeCode", PERSONAL_BIODATA, SYSTEM_CONTROLLED, "Employee code", true, false, "EmployeeCodeGeneratorService"),
            new FieldRule("serviceBookNumber", PERSONAL_BIODATA, PERMANENTLY_LOCKED, "Service Book number", true, false, "EmployeeService"),
            new FieldRule("fullName", PERSONAL_BIODATA, REPORT_DISCREPANCY, "Name", false, false, "PimsDataVerificationService"),
            new FieldRule("dateOfBirth", PERSONAL_BIODATA, REPORT_DISCREPANCY, "Date of birth", false, false, "PimsDataVerificationService"),
            new FieldRule("gender", PERSONAL_BIODATA, REPORT_DISCREPANCY, "Gender", false, false, "PimsDataVerificationService"),
            new FieldRule("panNumber", PERSONAL_BIODATA, REPORT_DISCREPANCY, "PAN", false, false, "PimsDataVerificationService"),
            new FieldRule("height", PERSONAL_BIODATA, REPORT_DISCREPANCY, "Height", false, false, "PimsDataVerificationService"),
            new FieldRule("personalMark", PERSONAL_BIODATA, REPORT_DISCREPANCY, "Personal mark of identification", false, false, "PimsDataVerificationService"),
            // Address
            new FieldRule("presentAddress", ADDRESS, REPORT_DISCREPANCY, "Present address", false, false, "PimsDataVerificationService"),
            new FieldRule("permanentAddress", ADDRESS, SPECIALISED_WORKFLOW, "Permanent address", true, false, "PermanentAddressChangeRequest"),
            new FieldRule("communicationAddress", ADDRESS, WORKFLOW_CONTROLLED, "Posting / communication address", true, false, "Movement / posting workflow"),
            // Social / statutory
            new FieldRule("socialProfile", SOCIAL_STATUTORY, REPORT_DISCREPANCY, "Social / statutory profile", false, false, "PimsDataVerificationService"),
            // Specialised workflows
            new FieldRule("bankAccount", BANK, SPECIALISED_WORKFLOW, "Bank account", true, false, "BankAccountChangeRequest"),
            new FieldRule("qualification", QUALIFICATION, SPECIALISED_WORKFLOW, "Qualification", true, false, "QualificationChangeRequest"),
            new FieldRule("pastService", PAST_SERVICE, REPORT_DISCREPANCY, "Past service", false, false, "PimsDataVerificationService"),
            new FieldRule("familyNominee", FAMILY_NOMINEE, SPECIALISED_WORKFLOW, "Family and nominees", true, false, "FamilyNomineeChangeRequest"),
            // Service / posting - never a generic profile change request
            new FieldRule("department", SERVICE_POSTING, WORKFLOW_CONTROLLED, "Department", true, true, "Movement / posting workflow"),
            new FieldRule("designation", SERVICE_POSTING, WORKFLOW_CONTROLLED, "Designation", true, true, "Promotion / posting workflow"),
            new FieldRule("dateOfJoining", SERVICE_POSTING, WORKFLOW_CONTROLLED, "Date of joining", true, true, "Appointment / joining workflow"),
            new FieldRule("status", SERVICE_POSTING, WORKFLOW_CONTROLLED, "Employment status", true, true, "Separation / lifecycle workflow"),
            new FieldRule("regionalOffice", SERVICE_POSTING, WORKFLOW_CONTROLLED, "Office", true, true, "Movement / posting workflow"),
            new FieldRule("dpc", SERVICE_POSTING, WORKFLOW_CONTROLLED, "Departmental purchase centre", true, true, "Movement / posting workflow"),
            new FieldRule("post", SERVICE_POSTING, WORKFLOW_CONTROLLED, "Sanctioned post", true, true, "Post incumbency workflow"),
            new FieldRule("gradeAndPay", SERVICE_POSTING, WORKFLOW_CONTROLLED, "Grade / pay", false, true, "Pay fixation / increment workflow"),
            new FieldRule("confirmation", SERVICE_POSTING, WORKFLOW_CONTROLLED, "Confirmation", false, true, "Confirmation workflow"),
            new FieldRule("promotion", SERVICE_POSTING, WORKFLOW_CONTROLLED, "Promotion", false, true, "Promotion workflow"),
            new FieldRule("transfer", SERVICE_POSTING, WORKFLOW_CONTROLLED, "Transfer", true, true, "Movement workflow"),
            new FieldRule("retirement", SERVICE_POSTING, WORKFLOW_CONTROLLED, "Retirement / superannuation", true, true, "Superannuation workflow"),
            new FieldRule("separation", SERVICE_POSTING, WORKFLOW_CONTROLLED, "Separation", true, true, "Separation workflow"));

    private PimsFieldGovernanceCatalogue() {
    }

    public static List<FieldRule> all() {
        return RULES;
    }

    public static Optional<FieldRule> find(String fieldCode) {
        if (fieldCode == null) {
            return Optional.empty();
        }
        return RULES.stream().filter(rule -> rule.fieldCode().equals(fieldCode)).findFirst();
    }

    /** May an employee raise a discrepancy against this field? Everything the employee cannot change directly may be challenged. */
    public static boolean discrepancyAllowed(FieldRule rule) {
        return rule.route() != DIRECT_SELF_UPDATE;
    }
}
