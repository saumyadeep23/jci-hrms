package in.gov.jci.hrms.dto;
import jakarta.validation.constraints.Size;
public record SeniorityPublishProvisionalRequest(@Size(max=300) String orderReference) {}
