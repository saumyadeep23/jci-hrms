package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.MedicalClaim;
import in.gov.jci.hrms.entity.PaymentChannel;
import in.gov.jci.hrms.entity.ReimbursementClaimStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface MedicalClaimRepository extends JpaRepository<MedicalClaim, Long>, JpaSpecificationExecutor<MedicalClaim> {

    Optional<MedicalClaim> findByClaimNumber(String claimNumber);

    /** Finance-approved, not yet picked up for payment - the Claims & Bill Workspace's payment-ready queue. */
    List<MedicalClaim> findByStatusAndPickedUpForPaymentFalse(ReimbursementClaimStatus status);

    /**
     * PayrollBatchComputationService.processBatch()'s per-employee pickup for claims HR Bill routed
     * to the salary batch - MED-7's {@code AndPaymentReadyFromAuthorityGateTrue} suffix is the
     * structural enforcement of the DF/MD gate on the payroll payment route (never bypassed by
     * only checking it in {@code ClaimsBillWorkspaceService}).
     */
    List<MedicalClaim> findByEmployee_IdAndStatusAndPaymentChannelAndPickedUpForPaymentFalseAndPaymentReadyFromAuthorityGateTrue(
            Long employeeId, ReimbursementClaimStatus status, PaymentChannel paymentChannel);

    // ---- MED-2: Claims Portal Foundation (ownership-scoped employee-portal reads) ----

    /** Own-claims listing, any status, newest first - mirrors TravelClaimDocumentService's "always listable" rule. */
    List<MedicalClaim> findByEmployee_EmployeeCodeOrderByCreatedAtDesc(String employeeCode);

    Optional<MedicalClaim> findByIdAndEmployee_EmployeeCode(Long id, String employeeCode);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from MedicalClaim c where c.id = :id")
    Optional<MedicalClaim> findByIdForUpdate(@Param("id") Long id);

    @Query(value = "SELECT nextval('medical_claim_ref_seq')", nativeQuery = true)
    long nextClaimRefSeq();

    // ---- MED-5/6: Bill Section / Finance workspace queues ----

    List<MedicalClaim> findByStatusOrderByCreatedAtAsc(ReimbursementClaimStatus status);

    /** Bill Section's "re-forward" queue: a claim Finance sent back, still shown in Bill Section's workspace. */
    List<MedicalClaim> findByStatusAndFinanceBillStatusOrderByCreatedAtAsc(
            ReimbursementClaimStatus status, in.gov.jci.hrms.entity.MedicalFinanceBillStatus financeBillStatus);

    // ---- MED-10: dashboards (read-only counts) ----

    long countByStatus(ReimbursementClaimStatus status);

    long countByStatusAndPhysicalBillStatus(ReimbursementClaimStatus status, in.gov.jci.hrms.entity.MedicalPhysicalBillStatus physicalBillStatus);

    long countByStatusAndFinanceBillStatus(ReimbursementClaimStatus status, in.gov.jci.hrms.entity.MedicalFinanceBillStatus financeBillStatus);

    long countByEmployee_EmployeeCodeAndStatus(String employeeCode, ReimbursementClaimStatus status);

    long countByEmployee_EmployeeCodeAndPaymentReadyFromAuthorityGateTrue(String employeeCode);

    /** MED-7's DF/MD queue: every sanctioned claim not yet payment-ready, for the dashboard to classify by decision state. */
    List<MedicalClaim> findByStatusAndPaymentReadyFromAuthorityGateFalse(ReimbursementClaimStatus status);

    long countByStatusAndPaymentReadyFromAuthorityGateTrueAndCutoffCycleYearAndCutoffCycleMonth(
            ReimbursementClaimStatus status, Integer cutoffCycleYear, Integer cutoffCycleMonth);
}
