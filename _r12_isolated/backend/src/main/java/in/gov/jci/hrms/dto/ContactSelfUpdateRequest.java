package in.gov.jci.hrms.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * PIMS Phase 2B-2 (Spec Section 4) - DIRECT_SELF_UPDATE for the two
 * genuinely low-risk personal contact fields (personal mobile, personal
 * email). Official email/official mobile stay HR-controlled (VIEW_ONLY for
 * ESS, unchanged) - see EmployeeService.updateOwnContact's javadoc for why
 * this endpoint deliberately cannot touch them. Same validation as the
 * corresponding EmployeeRequest fields.
 */
public record ContactSelfUpdateRequest(
        @NotBlank @Email @Size(max = 255) String personalEmail,
        @NotBlank @Pattern(regexp = "^[0-9]{10}$") String phone
) {
}
