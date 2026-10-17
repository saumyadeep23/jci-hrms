package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.PaymentChannel;
import in.gov.jci.hrms.entity.ReimbursementClaimStatus;
import in.gov.jci.hrms.entity.TadaClaim;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface TadaClaimRepository extends JpaRepository<TadaClaim, Long> {

    Optional<TadaClaim> findByClaimNumber(String claimNumber);

    /** Finance-approved, not yet picked up for payment - the Claims & Bill Workspace's payment-ready queue. */
    List<TadaClaim> findByStatusAndPickedUpForPaymentFalse(ReimbursementClaimStatus status);

    /** PayrollBatchComputationService.processBatch()'s per-employee pickup for claims HR Bill routed to the salary batch. */
    List<TadaClaim> findByEmployee_IdAndStatusAndPaymentChannelAndPickedUpForPaymentFalse(
            Long employeeId, ReimbursementClaimStatus status, PaymentChannel paymentChannel);
}
