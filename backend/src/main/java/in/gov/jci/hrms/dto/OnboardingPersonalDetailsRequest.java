package in.gov.jci.hrms.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import in.gov.jci.hrms.entity.BloodGroup;
import in.gov.jci.hrms.entity.Gender;
import in.gov.jci.hrms.entity.MaritalStatus;
import in.gov.jci.hrms.entity.Salutation;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/**
 * Onboarding wizard Step 1 (Personal Details) - PIMS_SPEC.md. cpfAcNo is
 * optional here (unlike panNumber) - left blank, EmployeeService.create()
 * auto-assigns the next sequential number at finalize time; HR only fills
 * it in for a genuine legacy PF ledger number.
 */
public record OnboardingPersonalDetailsRequest(
        @NotNull Salutation salutation,
        /** Mandatory; name-part rules (letters and single spaces, trimmed) are applied by PersonNameRules at finalisation. */
        @NotBlank @Size(max = 100) String firstName,
        /** Optional. */
        @Size(max = 100) String middleName,
        /** Optional (V146). */
        @Size(max = 100) String lastName,
        @NotNull Gender gender,
        @NotNull @Past LocalDate dateOfBirth,
        @NotNull MaritalStatus maritalStatus,
        BloodGroup bloodGroup,
        @NotBlank @Size(max = 50) String nationality,
        /** Legacy historical value only; normal onboarding must leave this null. */ @Size(max = 50) String motherTongue,
        @NotBlank @Pattern(regexp = "^[A-Z]{5}[0-9]{4}[A-Z]$") String panNumber,
        @Size(max = 20) String cpfAcNo,
        /** EPFO Universal Account Number - portable across employers, distinct from cpfAcNo. Optional. */
        @Pattern(regexp = "^[0-9]{12}$") String uanNo,
        @Pattern(regexp = "^[0-9]{12}$") String aadhaarNumber,
        @NotBlank @Email @Size(max = 255) String personalEmail,
        @Pattern(regexp = "^[A-Za-z0-9._%+-]+@jcimail\\.in$") String officialEmail,
        @NotBlank @Pattern(regexp = "^[0-9]{10}$") String phone,
        @Size(max = 20) String officialMobile,
        Long religionId,
        Long motherLanguageId,
        @Min(0) Integer heightFeet,
        @Min(0) @Max(11) Integer heightInches,
        @Size(max = 255) String personalMarkOfIdentification
) {
    /** Height is an optional feet/inches pair; recording only one component is not meaningful. */
    @AssertTrue(message = "heightFeet and heightInches must both be supplied, or both be omitted")
    @JsonIgnore
    public boolean isHeightComplete() {
        return (heightFeet == null) == (heightInches == null);
    }
}
