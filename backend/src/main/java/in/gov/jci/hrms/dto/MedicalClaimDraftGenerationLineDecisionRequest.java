package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.MedicalRateCategory;

/**
 * One employee review decision for a single proposed generation line, submitted as part of
 * {@code POST .../generation/{id}/apply}. {@code category} is required when {@code decision} is
 * {@code ACCEPT} and the line has no deterministic {@code categoryHint}. {@code reviewConfirmed}
 * is required (server-enforced) when the line itself is flagged {@code requiresReview}.
 */
public record MedicalClaimDraftGenerationLineDecisionRequest(
        Long generationLineId,
        String decision,
        MedicalRateCategory category,
        boolean reviewConfirmed,
        String resolutionNote) {
}
