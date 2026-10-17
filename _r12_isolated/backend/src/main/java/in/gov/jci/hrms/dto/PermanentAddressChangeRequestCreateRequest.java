package in.gov.jci.hrms.dto;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
public record PermanentAddressChangeRequestCreateRequest(@NotNull @Valid EmployeeAddressRequest proposedAddress, @NotBlank @Size(max=2000) String reason, @NotNull Long evidenceDocumentId) {}
