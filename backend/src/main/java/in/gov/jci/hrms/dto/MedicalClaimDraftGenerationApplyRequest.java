package in.gov.jci.hrms.dto;

import java.util.List;

public record MedicalClaimDraftGenerationApplyRequest(List<MedicalClaimDraftGenerationLineDecisionRequest> decisions) {
}
