package in.gov.jci.hrms.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.UUID;

/** Inputs deliberately omit employee ownership, actor identity, retention state and storage identity. */
public sealed interface PersonalFileGovernanceRequest {
 record PlaceDocumentHold(@NotNull Long documentId,@NotBlank String basis,@NotBlank String reason,@NotNull Instant expiresAt) implements PersonalFileGovernanceRequest {}
 record PlaceEmployeeHold(@NotNull Long employeeId,@NotBlank String basis,@NotBlank String reason,@NotNull Instant expiresAt) implements PersonalFileGovernanceRequest {}
 record PlaceDocumentTypeHold(@NotNull Long documentTypeId,@NotBlank String basis,@NotBlank String reason,@NotNull Instant expiresAt) implements PersonalFileGovernanceRequest {}
 record ReleaseHold(@NotBlank String reason) implements PersonalFileGovernanceRequest {}
 record RejectDisposition(@NotBlank String reason) implements PersonalFileGovernanceRequest {}
 record ExecutePurge(@NotNull UUID operationId) implements PersonalFileGovernanceRequest {}
}
