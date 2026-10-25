package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.MedicalClaimBillSectionDashboardResponse;
import in.gov.jci.hrms.dto.MedicalClaimDirectorFinanceDashboardResponse;
import in.gov.jci.hrms.dto.MedicalClaimEmployeeDashboardResponse;
import in.gov.jci.hrms.dto.MedicalClaimFinanceDashboardResponse;
import in.gov.jci.hrms.dto.MedicalClaimManagingDirectorDashboardResponse;
import in.gov.jci.hrms.entity.MedicalClaim;
import in.gov.jci.hrms.entity.MedicalClaimAuthorityDecisionType;
import in.gov.jci.hrms.entity.MedicalClaimFinanceSanction;
import in.gov.jci.hrms.entity.MedicalFinanceBillStatus;
import in.gov.jci.hrms.entity.MedicalPhysicalBillStatus;
import in.gov.jci.hrms.entity.ReimbursementClaimStatus;
import in.gov.jci.hrms.repository.MedicalClaimAuthorityDecisionRepository;
import in.gov.jci.hrms.repository.MedicalClaimFinanceSanctionRepository;
import in.gov.jci.hrms.repository.MedicalClaimRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/**
 * MED-10: read-only aggregation for the five role-specific dashboards named in the requirements
 * (Employee, Bill Section, Finance, Director Finance, Managing Director) - deliberately separate
 * from the operational screens (MED-3/5/6/7), never mutating anything.
 */
@Service
@Transactional(readOnly = true)
public class MedicalClaimDashboardService {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    private final MedicalClaimRepository claimRepository;
    private final MedicalClaimFinanceSanctionRepository sanctionRepository;
    private final MedicalClaimAuthorityDecisionRepository decisionRepository;

    public MedicalClaimDashboardService(MedicalClaimRepository claimRepository,
                                         MedicalClaimFinanceSanctionRepository sanctionRepository,
                                         MedicalClaimAuthorityDecisionRepository decisionRepository) {
        this.claimRepository = claimRepository;
        this.sanctionRepository = sanctionRepository;
        this.decisionRepository = decisionRepository;
    }

    public MedicalClaimEmployeeDashboardResponse employeeDashboard(String employeeCode) {
        return new MedicalClaimEmployeeDashboardResponse(
                claimRepository.countByEmployee_EmployeeCodeAndStatus(employeeCode, ReimbursementClaimStatus.DRAFT),
                claimRepository.countByEmployee_EmployeeCodeAndStatus(employeeCode, ReimbursementClaimStatus.SUBMITTED),
                claimRepository.countByEmployee_EmployeeCodeAndStatus(employeeCode, ReimbursementClaimStatus.VERIFIED_BY_HR),
                claimRepository.countByEmployee_EmployeeCodeAndStatus(employeeCode, ReimbursementClaimStatus.APPROVED_BY_FINANCE),
                claimRepository.countByEmployee_EmployeeCodeAndStatus(employeeCode, ReimbursementClaimStatus.REJECTED),
                claimRepository.countByEmployee_EmployeeCodeAndPaymentReadyFromAuthorityGateTrue(employeeCode));
    }

    public MedicalClaimBillSectionDashboardResponse billSectionDashboard() {
        return new MedicalClaimBillSectionDashboardResponse(
                claimRepository.countByStatusAndPhysicalBillStatus(ReimbursementClaimStatus.SUBMITTED, MedicalPhysicalBillStatus.PENDING),
                claimRepository.countByStatusAndPhysicalBillStatus(ReimbursementClaimStatus.SUBMITTED, MedicalPhysicalBillStatus.RECEIVED),
                claimRepository.countByStatusAndFinanceBillStatus(ReimbursementClaimStatus.VERIFIED_BY_HR, MedicalFinanceBillStatus.RETURNED_TO_BILL_SECTION));
    }

    public MedicalClaimFinanceDashboardResponse financeDashboard() {
        return new MedicalClaimFinanceDashboardResponse(
                claimRepository.countByStatusAndFinanceBillStatus(ReimbursementClaimStatus.VERIFIED_BY_HR, MedicalFinanceBillStatus.PENDING_EXAMINATION),
                claimRepository.countByStatusAndFinanceBillStatus(ReimbursementClaimStatus.VERIFIED_BY_HR, MedicalFinanceBillStatus.UNDER_EXAMINATION),
                claimRepository.countByStatusAndFinanceBillStatus(ReimbursementClaimStatus.VERIFIED_BY_HR, MedicalFinanceBillStatus.RETURNED_TO_BILL_SECTION));
    }

    /** Caller identity is verified by {@link MedicalClaimAuthorityGateService}'s own resolution before this is ever shown - this method itself is identity-agnostic. */
    public MedicalClaimDirectorFinanceDashboardResponse directorFinanceDashboard() {
        List<Long> awaiting = new ArrayList<>();
        for (MedicalClaim claim : claimRepository.findByStatusAndPaymentReadyFromAuthorityGateFalse(ReimbursementClaimStatus.APPROVED_BY_FINANCE)) {
            sanctionRepository.findTopByClaim_IdOrderByIdDesc(claim.getId()).ifPresent(sanction -> {
                if (decisionRepository.findBySanction_IdAndDecisionTypeIn(sanction.getId(),
                        List.of(MedicalClaimAuthorityDecisionType.DF_CONCURRENCE, MedicalClaimAuthorityDecisionType.DF_NON_CONCURRENCE)).isEmpty()) {
                    awaiting.add(claim.getId());
                }
            });
        }
        return new MedicalClaimDirectorFinanceDashboardResponse(awaiting.size(), awaiting);
    }

    /** Same identity caveat as {@link #directorFinanceDashboard()}. */
    public MedicalClaimManagingDirectorDashboardResponse managingDirectorDashboard() {
        List<Long> awaiting = new ArrayList<>();
        for (MedicalClaim claim : claimRepository.findByStatusAndPaymentReadyFromAuthorityGateFalse(ReimbursementClaimStatus.APPROVED_BY_FINANCE)) {
            Long sanctionId = sanctionRepository.findTopByClaim_IdOrderByIdDesc(claim.getId()).map(MedicalClaimFinanceSanction::getId).orElse(null);
            if (sanctionId == null) {
                continue;
            }
            boolean hasConcurrence = decisionRepository.findBySanction_IdAndDecisionTypeIn(sanctionId,
                    List.of(MedicalClaimAuthorityDecisionType.DF_CONCURRENCE)).isPresent();
            boolean hasMdDecision = decisionRepository.findBySanction_IdAndDecisionTypeIn(sanctionId,
                    List.of(MedicalClaimAuthorityDecisionType.MD_APPROVAL, MedicalClaimAuthorityDecisionType.MD_NON_APPROVAL)).isPresent();
            if (hasConcurrence && !hasMdDecision) {
                awaiting.add(claim.getId());
            }
        }
        PayrollAttendancePeriod currentCycle = PayrollAttendancePeriod.containing(LocalDate.now(IST));
        long approvedInCycle = claimRepository.countByStatusAndPaymentReadyFromAuthorityGateTrueAndCutoffCycleYearAndCutoffCycleMonth(
                ReimbursementClaimStatus.APPROVED_BY_FINANCE, currentCycle.cycleYear(), currentCycle.cycleMonth());
        return new MedicalClaimManagingDirectorDashboardResponse(
                awaiting.size(), awaiting, currentCycle.cycleYear(), currentCycle.cycleMonth(), approvedInCycle);
    }
}
