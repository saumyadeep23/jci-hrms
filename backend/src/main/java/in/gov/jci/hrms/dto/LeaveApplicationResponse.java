package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.CombinedLeaveGroup;
import in.gov.jci.hrms.entity.LeaveApplication;
import in.gov.jci.hrms.entity.LeaveApplicationStatus;
import in.gov.jci.hrms.entity.LeaveSession;
import in.gov.jci.hrms.entity.LeaveWorkflowStage;
import in.gov.jci.hrms.entity.PostMaster;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public record LeaveApplicationResponse(
        Long id,
        Long employeeId,
        String employeeCode,
        Long leaveTypeId,
        String leaveTypeCode,
        LocalDate startDate,
        LocalDate endDate,
        BigDecimal totalDays,
        String reason,
        LeaveApplicationStatus status,
        LeaveSession leaveSession,
        Long approverPostId,
        String approverPostTitle,
        Long approverEmployeeId,
        String approverEmployeeCode,
        LeaveWorkflowStage workflowStage,
        Long currentAssignedToEmployeeId,
        String currentAssignedToName,
        String currentAssignedToDesignation,
        UUID groupApplicationId,
        Long rhEntryId,
        BigDecimal debitedEnjoyableDays,
        BigDecimal debitedEncashableDays,
        boolean outstationIntent,
        Instant outstationDepartureAt,
        Instant outstationReturnAt,
        String outstationAddress,
        String outstationContact,
        in.gov.jci.hrms.entity.CommutedLeaveCategory commutedCategory,
        Long medicalDocumentId,
        in.gov.jci.hrms.entity.DocumentVerificationStatus medicalVerificationStatus,
        Long fitnessDocumentId,
        in.gov.jci.hrms.entity.DocumentVerificationStatus fitnessVerificationStatus,
        LocalDate actualResumptionDate,
        Instant createdAt,
        Instant updatedAt,
        /** JCI leave policy: how the approved days are accounted (BALANCE / NON_DEBIT / ADVANCE_HPL) and the pay consequence Payroll must apply. */
        String accountingMode,
        String payConsequence,
        boolean payrollIntegrationPending,
        String policyClause,
        java.util.Map<String, Object> categoryDetails,
        boolean abroadVisit,
        boolean personnelCleared,
        /** The rule (or an abroad visit) requires the Personnel Department clearance before sanction. */
        boolean personnelClearanceRequired
) {
    /** Pre-policy shape kept for existing callers. */
    public LeaveApplicationResponse(Long id, Long employeeId, String employeeCode, Long leaveTypeId, String leaveTypeCode, LocalDate startDate, LocalDate endDate, BigDecimal totalDays,
            String reason, LeaveApplicationStatus status, LeaveSession leaveSession, Long approverPostId, String approverPostTitle, Long approverEmployeeId, String approverEmployeeCode,
            LeaveWorkflowStage workflowStage, Long currentAssignedToEmployeeId, String currentAssignedToName, String currentAssignedToDesignation, UUID groupApplicationId, Long rhEntryId,
            BigDecimal debitedEnjoyableDays, BigDecimal debitedEncashableDays, boolean outstationIntent, Instant outstationDepartureAt, Instant outstationReturnAt, String outstationAddress,
            String outstationContact, in.gov.jci.hrms.entity.CommutedLeaveCategory commutedCategory, Long medicalDocumentId, in.gov.jci.hrms.entity.DocumentVerificationStatus medicalVerificationStatus,
            Long fitnessDocumentId, in.gov.jci.hrms.entity.DocumentVerificationStatus fitnessVerificationStatus, LocalDate actualResumptionDate, Instant createdAt, Instant updatedAt) {
        this(id, employeeId, employeeCode, leaveTypeId, leaveTypeCode, startDate, endDate, totalDays, reason, status, leaveSession, approverPostId, approverPostTitle, approverEmployeeId,
                approverEmployeeCode, workflowStage, currentAssignedToEmployeeId, currentAssignedToName, currentAssignedToDesignation, groupApplicationId, rhEntryId, debitedEnjoyableDays,
                debitedEncashableDays, outstationIntent, outstationDepartureAt, outstationReturnAt, outstationAddress, outstationContact, commutedCategory, medicalDocumentId,
                medicalVerificationStatus, fitnessDocumentId, fitnessVerificationStatus, actualResumptionDate, createdAt, updatedAt, null, null, false, null, null, false, false, false);
    }

    public static LeaveApplicationResponse from(LeaveApplication application) {
        PostMaster approverPost = application.getApproverPost();
        Employee approverEmployee = application.getApproverEmployee();
        Employee currentAssignedTo = application.getCurrentAssignedTo();

        return new LeaveApplicationResponse(
                application.getId(),
                application.getEmployee().getId(),
                application.getEmployee().getEmployeeCode(),
                application.getLeaveType().getId(),
                CombinedLeaveGroup.code(application),
                CombinedLeaveGroup.start(application),
                CombinedLeaveGroup.end(application),
                CombinedLeaveGroup.days(application),
                application.getReason(),
                application.getStatus(),
                application.getLeaveSession(),
                approverPost != null ? approverPost.getId() : null,
                approverPost != null ? approverPost.getTitle() : null,
                approverEmployee != null ? approverEmployee.getId() : null,
                approverEmployee != null ? approverEmployee.getEmployeeCode() : null,
                application.getWorkflowStage(),
                currentAssignedTo != null ? currentAssignedTo.getId() : null,
                currentAssignedTo != null ? currentAssignedTo.getFullName() : null,
                currentAssignedTo != null && currentAssignedTo.getDesignation() != null ? currentAssignedTo.getDesignation().getTitle() : null,
                application.getGroupApplicationId(),
                application.getRhEntry() != null ? application.getRhEntry().getId() : null,
                application.getDebitedEnjoyableDays(),
                application.getDebitedEncashableDays(),
                application.isOutstationIntent(),
                application.getOutstationDepartureAt(),
                application.getOutstationReturnAt(),
                application.getOutstationAddress(),
                application.getOutstationContact(),
                application.getCommutedCategory(),
                application.getMedicalDocument()!=null?application.getMedicalDocument().getId():null,
                application.getMedicalVerificationStatus(),
                application.getFitnessDocument()!=null?application.getFitnessDocument().getId():null,
                application.getFitnessVerificationStatus(),
                application.getActualResumptionDate(),
                application.getCreatedAt(),
                application.getUpdatedAt(),
                application.getAccountingMode(),
                application.getPayConsequence(),
                application.getPolicySnapshot() != null && Boolean.TRUE.equals(application.getPolicySnapshot().get("payrollIntegrationPending")),
                application.getPolicySnapshot() == null || application.getPolicySnapshot().get("sourceClause") == null ? null : String.valueOf(application.getPolicySnapshot().get("sourceClause")),
                application.getCategoryDetails(),
                application.isAbroadVisit(),
                application.getPersonnelClearedAt() != null,
                application.getPolicySnapshot() != null && Boolean.TRUE.equals(application.getPolicySnapshot().get("requiresPersonnelClearance"))
        );
    }
}

