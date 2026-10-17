package in.gov.jci.hrms.dto;
import jakarta.validation.constraints.NotNull;
public record EvidenceVerificationRequest(@NotNull Boolean approved,String remarks){}
