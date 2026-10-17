package in.gov.jci.hrms.dto;
import jakarta.validation.constraints.Size;
public record SeniorityFinalApproveRequest(@Size(max=300) String orderReference, String remarks) {}
