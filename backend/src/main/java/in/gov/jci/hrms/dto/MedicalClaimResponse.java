package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.EmployeeDependent;
import in.gov.jci.hrms.entity.MedicalClaim;
import in.gov.jci.hrms.entity.MedicalDraftPreparationStatus;
import in.gov.jci.hrms.entity.ReimbursementClaimStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public record MedicalClaimResponse(
        Long id,
        String claimNumber,
        Long employeeId,
        String employeeCode,
        Long dependentId,
        String dependentName,
        BigDecimal totalClaimedAmount,
        BigDecimal totalAllowedAmount,
        ReimbursementClaimStatus status,
        LocalDate submissionDate,
        String verifiedBy,
        String approvedByFinance,
        String treatmentDescription,
        String illnessLocation,
        LocalDate treatmentStartDate,
        LocalDate treatmentCompletionDate,
        boolean continuingTreatment,
        int currentVersion,
        MedicalDraftPreparationStatus draftPreparationStatus,
        Instant createdAt,
        Instant updatedAt,
        List<MedicalClaimItemResponse> items,
        List<MedicalClaimBillLineResponse> billLines
) {
    public static MedicalClaimResponse from(MedicalClaim claim, List<MedicalClaimItemResponse> items) {
        return from(claim, items, List.of());
    }

    public static MedicalClaimResponse from(MedicalClaim claim, List<MedicalClaimItemResponse> items,
                                              List<MedicalClaimBillLineResponse> billLines) {
        EmployeeDependent dependent = claim.getDependent();
        return new MedicalClaimResponse(
                claim.getId(),
                claim.getClaimNumber(),
                claim.getEmployee().getId(),
                claim.getEmployee().getEmployeeCode(),
                dependent != null ? dependent.getId() : null,
                dependent != null ? dependent.getName() : null,
                claim.getTotalClaimedAmount(),
                claim.getTotalAllowedAmount(),
                claim.getStatus(),
                claim.getSubmissionDate(),
                claim.getVerifiedBy(),
                claim.getApprovedByFinance(),
                claim.getTreatmentDescription(),
                claim.getIllnessLocation(),
                claim.getTreatmentStartDate(),
                claim.getTreatmentCompletionDate(),
                claim.isContinuingTreatment(),
                claim.getCurrentVersion(),
                claim.getDraftPreparationStatus(),
                claim.getCreatedAt(),
                claim.getUpdatedAt(),
                items,
                billLines
        );
    }

    /** Splices in bill lines fetched separately (MedicalClaimBillLineService), without rebuilding the rest. */
    public MedicalClaimResponse withBillLines(List<MedicalClaimBillLineResponse> billLines) {
        return new MedicalClaimResponse(id, claimNumber, employeeId, employeeCode, dependentId, dependentName,
                totalClaimedAmount, totalAllowedAmount, status, submissionDate, verifiedBy, approvedByFinance,
                treatmentDescription, illnessLocation, treatmentStartDate, treatmentCompletionDate,
                continuingTreatment, currentVersion, draftPreparationStatus, createdAt, updatedAt, items, billLines);
    }
}
