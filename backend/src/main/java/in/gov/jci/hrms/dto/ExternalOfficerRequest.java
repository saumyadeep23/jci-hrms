package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.Gender;
import in.gov.jci.hrms.entity.Salutation;
import in.gov.jci.hrms.entity.MaritalStatus;
import jakarta.validation.constraints.*;
import java.time.LocalDate;
import java.util.UUID;

/** A charge appointment, without recruitment, pay fixation, CPF or biometric data. */
public record ExternalOfficerRequest(
    @NotNull Salutation salutation, @NotBlank @Size(max=100) String firstName, @Size(max=100) String lastName,
    @NotNull Gender gender, @NotNull MaritalStatus maritalStatus, @NotNull @Past LocalDate dateOfBirth,
    @NotBlank @Pattern(regexp="[A-Z]{5}[0-9]{4}[A-Z]") String panNumber,
    @NotBlank @Email @Size(max=255) String officialEmail, @NotBlank @Size(max=20) String phone,
    @NotBlank @Size(max=255) String parentOrganisation, @NotBlank @Size(max=255) String parentDesignation,
    @NotNull Long departmentId, @NotNull Long designationId, @NotNull Long officeId,
    @NotBlank @Size(max=100) String orderReference, @NotBlank @Size(max=500) String orderDocument,
    @NotNull LocalDate orderDate,
    @NotNull LocalDate chargeFrom, LocalDate chargeTo,
    boolean parentEmailVerified, @NotBlank @Size(max=50) String tadaScaleCode,
    Long postId, UUID functionalRoleId,
    @NotBlank @Size(max=150) String bankName, @NotBlank @Size(max=150) String bankBranch,
    @NotBlank @Pattern(regexp="[0-9]{6,35}") String bankAccountNumber,
    @NotBlank @Pattern(regexp="[A-Z]{4}0[A-Z0-9]{6}") String bankIfsc,
    @NotBlank @Size(max=500) String bankDocument, @AssertTrue boolean bankVerified
) {}
