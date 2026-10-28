package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.MedicalClaimDraftGeneration;

import java.time.Instant;
import java.util.List;

public record MedicalClaimDraftGenerationResponse(
        Long id,
        String runUuid,
        String status,
        String requestedByEmployeeCode,
        Instant requestedAt,
        Instant completedAt,
        String providerCode,
        String providerVersion,
        int documentCount,
        String warningCodes,
        String failureReason,
        List<MedicalClaimDraftGenerationLineResponse> lines) {

    public static MedicalClaimDraftGenerationResponse from(MedicalClaimDraftGeneration generation,
                                                              List<MedicalClaimDraftGenerationLineResponse> lines) {
        return new MedicalClaimDraftGenerationResponse(
                generation.getId(),
                generation.getRunUuid().toString(),
                generation.getStatus().name(),
                generation.getRequestedBy().getEmployeeCode(),
                generation.getRequestedAt(),
                generation.getCompletedAt(),
                generation.getProviderCode(),
                generation.getProviderVersion(),
                generation.getDocumentCount(),
                generation.getWarningCodes(),
                generation.getFailureReason(),
                lines);
    }
}
