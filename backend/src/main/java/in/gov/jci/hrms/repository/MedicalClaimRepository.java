package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.MedicalClaim;
import in.gov.jci.hrms.entity.PaymentChannel;
import in.gov.jci.hrms.entity.ReimbursementClaimStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface MedicalClaimRepository extends JpaRepository<MedicalClaim, Long> {

    Optional<MedicalClaim> findByClaimNumber(String claimNumber);

    /** Finance-approved, not yet picked up for payment - the Claims & Bill Workspace's payment-ready queue. */
    List<MedicalClaim> findByStatusAndPickedUpForPaymentFalse(ReimbursementClaimStatus status);

    /** PayrollBatchComputationService.processBatch()'s per-employee pickup for claims HR Bill routed to the salary batch. */
    List<MedicalClaim> findByEmployee_IdAndStatusAndPaymentChannelAndPickedUpForPaymentFalse(
            Long employeeId, ReimbursementClaimStatus status, PaymentChannel paymentChannel);
}
