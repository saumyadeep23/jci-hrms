package in.gov.jci.hrms.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import in.gov.jci.hrms.entity.CeaClaimStatus;
import in.gov.jci.hrms.entity.CeaClaimType;
import in.gov.jci.hrms.entity.EmployeeCeaClaim;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public record CeaClaimResponse(
        Long id,
        String claimNo,
        Long employeeId,
        String employeeCode,
        String fullName,
        Long dependentId,
        String dependentName,
        String academicYear,
        CeaClaimType claimType,
        String schoolName,
        String schoolRegNo,
        String standardClass,
        LocalDate periodFrom,
        LocalDate periodTo,
        BigDecimal claimedAmount,
        BigDecimal admissibleAmount,
        BigDecimal passedAmount,
        CeaClaimStatus claimStatus,
        Long verifiedByOfficerId,
        @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "dd-MM-yyyy HH:mm:ss", timezone = "Asia/Kolkata") Instant verifiedAt,
        String sanctionOrderNo,
        LocalDate sanctionDate,
        Long sanctionedByOfficerId,
        String billNo,
        LocalDate billDate,
        Long passedByOfficerId,
        @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "dd-MM-yyyy HH:mm:ss", timezone = "Asia/Kolkata") Instant passedAt,
        boolean isPayrollProcessed,
        Long payrollBatchId,
        /** True once the claim has been picked up into a payroll batch - distinct from {@code disbursedAt}, which is only set once that batch has actually been disbursed/paid. */
        boolean payrollInclusion,
        @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "dd-MM-yyyy HH:mm:ss", timezone = "Asia/Kolkata") Instant disbursedAt,
        String supportingDocRef,
        boolean spousalDeclarationAccepted,
        String rejectionReason,
        List<CeaClaimDocumentResponse> documents,
        @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "dd-MM-yyyy HH:mm:ss", timezone = "Asia/Kolkata") Instant createdAt,
        @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "dd-MM-yyyy HH:mm:ss", timezone = "Asia/Kolkata") Instant updatedAt
) {
    public static CeaClaimResponse from(EmployeeCeaClaim claim) {
        return from(claim, List.of());
    }

    public static CeaClaimResponse from(EmployeeCeaClaim claim, List<CeaClaimDocumentResponse> documents) {
        return new CeaClaimResponse(
                claim.getId(),
                claim.getClaimNo(),
                claim.getEmployee().getId(),
                claim.getEmployee().getEmployeeCode(),
                claim.getEmployee().getFullName(),
                claim.getDependent().getId(),
                claim.getDependent().getName(),
                claim.getAcademicYear(),
                claim.getClaimType(),
                claim.getSchoolName(),
                claim.getSchoolRegNo(),
                claim.getStandardClass(),
                claim.getPeriodFrom(),
                claim.getPeriodTo(),
                claim.getClaimedAmount(),
                claim.getAdmissibleAmount(),
                claim.getPassedAmount(),
                claim.getClaimStatus(),
                claim.getVerifiedByOfficer() != null ? claim.getVerifiedByOfficer().getId() : null,
                claim.getVerifiedAt(),
                claim.getSanctionOrderNo(),
                claim.getSanctionDate(),
                claim.getSanctionedByOfficer() != null ? claim.getSanctionedByOfficer().getId() : null,
                claim.getBillNo(),
                claim.getBillDate(),
                claim.getPassedByOfficer() != null ? claim.getPassedByOfficer().getId() : null,
                claim.getPassedAt(),
                claim.isPayrollProcessed(),
                claim.getPayrollBatch() != null ? claim.getPayrollBatch().getId() : null,
                claim.getPayrollBatch() != null,
                claim.getPayrollBatch() != null ? claim.getPayrollBatch().getDisbursedAt() : null,
                claim.getSupportingDocRef(),
                claim.isSpousalDeclarationAccepted(),
                claim.getRejectionReason(),
                documents,
                claim.getCreatedAt(),
                claim.getUpdatedAt()
        );
    }
}
