package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.ArrearBillBatchStatus;
import in.gov.jci.hrms.entity.ArrearBillLine;
import in.gov.jci.hrms.entity.ArrearBillType;
import in.gov.jci.hrms.entity.PaymentChannel;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ArrearBillLineRepository extends JpaRepository<ArrearBillLine, Long> {
    List<ArrearBillLine> findByBatch_Id(Long batchId);

    /** Prior-disbursement check (also DB-enforced by uq_arrear_line_order_employee - see V205). */
    boolean existsByEmployee_IdAndArrearTypeAndSourceOrderRef(Long employeeId, ArrearBillType arrearType, String sourceOrderRef);

    /** ArrearBillService.route()'s SUPPLEMENTARY_BILL lines still awaiting a claim_supplementary_bills row. */
    List<ArrearBillLine> findByBatch_IdAndPaymentChannelAndClaimSupplementaryBillIdIsNull(Long batchId, PaymentChannel paymentChannel);

    /** PayrollBatchComputationService.processBatch()'s per-employee pickup for SALARY_BATCH-routed lines (batch status ROUTED) not yet swept into a payroll batch. */
    List<ArrearBillLine> findByEmployee_IdAndPaymentChannelAndPayrollBatchIsNullAndBatch_Status(
            Long employeeId, PaymentChannel paymentChannel, ArrearBillBatchStatus batchStatus);

    /** PayrollReadinessService's cross-employee count/total of SALARY_BATCH-routed arrear lines still awaiting a batch sweep - same filter as the per-employee finder above, without the employee scope. */
    List<ArrearBillLine> findByPaymentChannelAndPayrollBatchIsNullAndBatch_Status(
            PaymentChannel paymentChannel, ArrearBillBatchStatus batchStatus);
}
