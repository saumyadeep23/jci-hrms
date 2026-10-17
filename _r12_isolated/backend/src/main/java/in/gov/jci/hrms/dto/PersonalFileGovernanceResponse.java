package in.gov.jci.hrms.dto;
import java.util.UUID;
/** Safe DTOs: no storage key, filesystem path, binary, secret, or actor-supplied authority. */
public record PersonalFileGovernanceResponse(Long id,String status,UUID operationId) {}
