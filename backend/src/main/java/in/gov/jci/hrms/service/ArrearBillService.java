package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.ArrearBillBatchRepository;
import in.gov.jci.hrms.repository.ArrearBillLineRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Arrear Bill Ledger: Bill Section enters a sanctioned arrear order's quantum (computed elsewhere,
 * e.g. by Pers section from a promotion/pay-fixation/pay-revision order), verifies it against the
 * order, HR-finalizes it, then each line routes to {@link ClaimSupplementaryBillService} for
 * Finance authorization and payment. No automated calculation happens here - see V205's migration
 * comment and the Employee Claims & Bill Workspace plan's "Arrear engine scope" decision.
 */
@Service
@Transactional(readOnly = true)
public class ArrearBillService {

    private final ArrearBillBatchRepository batchRepository;
    private final ArrearBillLineRepository lineRepository;
    private final EmployeeRepository employeeRepository;
    private final ClaimSupplementaryBillService claimSupplementaryBillService;

    public ArrearBillService(ArrearBillBatchRepository batchRepository, ArrearBillLineRepository lineRepository,
                              EmployeeRepository employeeRepository, ClaimSupplementaryBillService claimSupplementaryBillService) {
        this.batchRepository = batchRepository;
        this.lineRepository = lineRepository;
        this.employeeRepository = employeeRepository;
        this.claimSupplementaryBillService = claimSupplementaryBillService;
    }

    @Transactional
    public ArrearBillBatch prepareBatch(ArrearBillType arrearType, String sourceOrderRef, LocalDate sourceOrderDate,
                                         LocalDate retroPeriodFrom, LocalDate retroPeriodTo, Long preparedByEmployeeId) {
        Employee maker = employee(preparedByEmployeeId);
        return batchRepository.save(new ArrearBillBatch(arrearType, sourceOrderRef, sourceOrderDate, retroPeriodFrom, retroPeriodTo, maker));
    }

    /**
     * requestedChannel is resolved once, here, against the employee's current payroll-active status
     * (matches PayrollBatchComputationService.processBatch()'s own EmployeeStatus.ACTIVE selection -
     * only an active employee can ever actually be swept into a salary batch): an inactive employee
     * is always forced to SUPPLEMENTARY_BILL regardless of what was requested; an active employee
     * gets whatever was requested, defaulting to SUPPLEMENTARY_BILL (the already-fully-working path)
     * when unspecified.
     */
    @Transactional
    public ArrearBillLine addLine(Long batchId, Long employeeId, BigDecimal grossArrearAmount,
                                   BigDecimal cpfEmployerContributionArrear, BigDecimal npsEmployerContributionArrear,
                                   BigDecimal deductionsAmount, String paymentMethod, PaymentChannel requestedChannel) {
        ArrearBillBatch batch = batch(batchId);
        if (batch.getStatus() != ArrearBillBatchStatus.DRAFT) {
            throw rule("ARREAR_BATCH_NOT_EDITABLE");
        }
        Employee emp = employee(employeeId);
        if(emp.isExternalOfficer()) throw rule("EXTERNAL_OFFICER_NOT_ELIGIBLE_FOR_SALARY_ARREARS");
        if (lineRepository.existsByEmployee_IdAndArrearTypeAndSourceOrderRef(employeeId, batch.getArrearType(), batch.getSourceOrderRef())) {
            throw rule("ARREAR_ALREADY_ENTERED_FOR_THIS_ORDER");
        }
        if (grossArrearAmount == null || grossArrearAmount.signum() <= 0) {
            throw rule("ARREAR_AMOUNT_REQUIRED");
        }
        PaymentChannel resolvedChannel = resolvePaymentChannel(emp, requestedChannel);
        return lineRepository.save(new ArrearBillLine(batch, emp, grossArrearAmount, cpfEmployerContributionArrear,
                npsEmployerContributionArrear, deductionsAmount, paymentMethod, resolvedChannel));
    }

    /** Mirrors PayrollBatchComputationService.processBatch()'s own employeeRepository.findByStatus(EmployeeStatus.ACTIVE) selection. */
    public static boolean isSalaryBatchEligible(Employee employee) {
        return employee.getStatus() == EmployeeStatus.ACTIVE && !employee.isExternalOfficer();
    }

    private PaymentChannel resolvePaymentChannel(Employee employee, PaymentChannel requestedChannel) {
        if (!isSalaryBatchEligible(employee)) {
            if (requestedChannel == PaymentChannel.SALARY_BATCH) {
                throw rule("INACTIVE_EMPLOYEE_REQUIRES_SUPPLEMENTARY_BILL");
            }
            return PaymentChannel.SUPPLEMENTARY_BILL;
        }
        return requestedChannel == null ? PaymentChannel.SUPPLEMENTARY_BILL : requestedChannel;
    }

    /** Checker verifies against the source order; must not be the same person who prepared the batch. */
    @Transactional
    public ArrearBillBatch verify(Long batchId, Long verifierEmployeeId) {
        ArrearBillBatch batch = batch(batchId);
        if (batch.getStatus() != ArrearBillBatchStatus.DRAFT) {
            throw rule("ARREAR_BATCH_NOT_VERIFIABLE");
        }
        if (lineRepository.findByBatch_Id(batchId).isEmpty()) {
            throw rule("ARREAR_BATCH_HAS_NO_LINES");
        }
        if (verifierEmployeeId.equals(batch.getPreparedBy().getId())) {
            throw rule("FINANCIAL_APPROVAL_CONFLICT");
        }
        batch.markVerified(employee(verifierEmployeeId));
        return batch;
    }

    /** HR finalisation - the batch is now ready to route to Finance via claim_supplementary_bills. */
    @Transactional
    public ArrearBillBatch finalizeBatch(Long batchId, Long finalizedByEmployeeId) {
        ArrearBillBatch batch = batch(batchId);
        if (batch.getStatus() != ArrearBillBatchStatus.HR_VERIFIED) {
            throw rule("ARREAR_BATCH_NOT_FINALIZABLE");
        }
        batch.markFinalized(employee(finalizedByEmployeeId));
        return batch;
    }

    /**
     * Dispatches every line to its own resolved channel: SUPPLEMENTARY_BILL lines get a
     * ClaimSupplementaryBill created now (idempotent); SALARY_BATCH lines are left as-is - they're
     * picked up later, per employee, whenever a payroll batch is next calculated (see
     * PayrollBatchComputationService.processBatch()). The batch moves to ROUTED either way: "routed"
     * means HR Bill's job on this order is done, not that every rupee has moved yet.
     */
    @Transactional
    public ArrearBillBatch route(Long batchId, Long actorEmployeeId) {
        ArrearBillBatch batch = batch(batchId);
        if (batch.getStatus() != ArrearBillBatchStatus.HR_FINALIZED) {
            throw rule("ARREAR_BATCH_NOT_ROUTABLE");
        }
        Employee maker = employee(actorEmployeeId);
        List<ArrearBillLine> pendingSupplementary = lineRepository.findByBatch_IdAndPaymentChannelAndClaimSupplementaryBillIdIsNull(
                batchId, PaymentChannel.SUPPLEMENTARY_BILL);
        for (ArrearBillLine line : pendingSupplementary) {
            ClaimSupplementaryBill bill = claimSupplementaryBillService.createFor(
                    "ARREAR_" + line.getArrearType().name(), line.getId(), batch.getSourceOrderRef(),
                    line.getEmployee(), line.getNetPayableAmount(), maker);
            line.linkClaimSupplementaryBill(bill.getId());
        }
        batch.markRouted();
        return batch;
    }

    @Transactional
    public ArrearBillBatch reject(Long batchId) {
        ArrearBillBatch batch = batch(batchId);
        if (batch.getStatus() == ArrearBillBatchStatus.ROUTED) {
            throw rule("ARREAR_BATCH_ALREADY_ROUTED");
        }
        batch.reject();
        return batch;
    }

    public List<ArrearBillBatch> list() {
        return batchRepository.findAllByOrderByIdDesc();
    }

    public List<ArrearBillLine> lines(Long batchId) {
        return lineRepository.findByBatch_Id(batchId);
    }

    private ArrearBillBatch batch(Long id) {
        return batchRepository.findById(id).orElseThrow(() -> rule("ARREAR_BATCH_NOT_FOUND"));
    }

    private Employee employee(Long id) {
        if (id == null) {
            throw rule("ACTOR_EMPLOYEE_REQUIRED");
        }
        return employeeRepository.findById(id).orElseThrow(() -> rule("EMPLOYEE_NOT_FOUND"));
    }

    private BusinessRuleViolationException rule(String code) {
        return new BusinessRuleViolationException(code);
    }
}
