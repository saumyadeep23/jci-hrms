package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.PaymentReadyItemResponse;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.EmployeeCeaClaimRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.LeaveEncashmentApplicationRepository;
import in.gov.jci.hrms.repository.MedicalClaimRepository;
import in.gov.jci.hrms.repository.TadaClaimRepository;
import org.springframework.stereotype.Service;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * Employee Claims &amp; Bill Workspace's read-only aggregation across modules that already have a
 * "financially approved, payment-ready" status, plus the two "pick up for payment" actions
 * (TA/DA, Medical) that create a {@link ClaimSupplementaryBill} - this workspace's own surface,
 * not a change to either claim's own verify/approve lifecycle (both untouched).
 */
@Service
@Transactional(readOnly = true)
public class ClaimsBillWorkspaceService {

    private final EmployeeCeaClaimRepository ceaClaimRepository;
    private final LeaveEncashmentApplicationRepository encashmentRepository;
    private final TadaClaimRepository tadaClaimRepository;
    private final MedicalClaimRepository medicalClaimRepository;
    private final EmployeeRepository employeeRepository;
    private final ClaimSupplementaryBillService claimSupplementaryBillService;

    public ClaimsBillWorkspaceService(EmployeeCeaClaimRepository ceaClaimRepository,
                                       LeaveEncashmentApplicationRepository encashmentRepository,
                                       TadaClaimRepository tadaClaimRepository,
                                       MedicalClaimRepository medicalClaimRepository,
                                       EmployeeRepository employeeRepository,
                                       ClaimSupplementaryBillService claimSupplementaryBillService) {
        this.ceaClaimRepository = ceaClaimRepository;
        this.encashmentRepository = encashmentRepository;
        this.tadaClaimRepository = tadaClaimRepository;
        this.medicalClaimRepository = medicalClaimRepository;
        this.employeeRepository = employeeRepository;
        this.claimSupplementaryBillService = claimSupplementaryBillService;
    }

    public List<PaymentReadyItemResponse> listPaymentReady() {
        return listPaymentReady(null, null);
    }

    public List<PaymentReadyItemResponse> listPaymentReady(Specification<MedicalClaim> medicalScope,
                                                          Specification<EmployeeCeaClaim> ceaScope) {
        List<PaymentReadyItemResponse> items = new ArrayList<>();
        Specification<EmployeeCeaClaim> ceaReady = (root, query, cb) -> cb.and(
                cb.equal(root.get("claimStatus"), CeaClaimStatus.BILL_PASSED), cb.isFalse(root.get("payrollProcessed")));
        List<EmployeeCeaClaim> ceaClaims = ceaScope == null
                ? ceaClaimRepository.findByClaimStatusAndPayrollProcessedFalse(CeaClaimStatus.BILL_PASSED)
                : ceaClaimRepository.findAll(ceaScope.and(ceaReady));
        for (EmployeeCeaClaim c : ceaClaims) {
            items.add(new PaymentReadyItemResponse("CEA_REIMBURSEMENT", c.getId(), c.getEmployee().getId(),
                    c.getEmployee().getEmployeeCode(), c.getEmployee().getFullName(),
                    c.getPassedAmount() != null ? c.getPassedAmount() : c.getAdmissibleAmount(), c.getBillNo(), c.getClaimStatus().name(),
                    ArrearBillService.isSalaryBatchEligible(c.getEmployee()), "SALARY_BATCH"));
        }
        for (LeaveEncashmentApplication e : encashmentRepository.findByPayrollEligibleTrueAndPayrollProcessedFalse()) {
            items.add(new PaymentReadyItemResponse("LEAVE_ENCASHMENT", e.getId(), e.getEmployee().getId(),
                    e.getEmployee().getEmployeeCode(), e.getEmployee().getFullName(),
                    e.getGrossAmount(), null, "PAYROLL_ELIGIBLE",
                    ArrearBillService.isSalaryBatchEligible(e.getEmployee()), "SALARY_BATCH"));
        }
        for (TadaClaim c : tadaClaimRepository.findByStatusAndPickedUpForPaymentFalse(ReimbursementClaimStatus.APPROVED_BY_FINANCE)) {
            items.add(new PaymentReadyItemResponse("TADA_REIMBURSEMENT", c.getId(), c.getEmployee().getId(),
                    c.getEmployee().getEmployeeCode(), c.getEmployee().getFullName(),
                    c.getOutOfPocketAllowed() != null ? c.getOutOfPocketAllowed() : c.getOutOfPocketClaimed(),
                    c.getClaimNumber(), c.getStatus().name(),
                    ArrearBillService.isSalaryBatchEligible(c.getEmployee()), c.getPaymentChannel() == null ? null : c.getPaymentChannel().name()));
        }
        Specification<MedicalClaim> medicalReady = (root, query, cb) -> cb.and(
                cb.equal(root.get("status"), ReimbursementClaimStatus.APPROVED_BY_FINANCE), cb.isFalse(root.get("pickedUpForPayment")));
        List<MedicalClaim> medicalClaims = medicalScope == null
                ? medicalClaimRepository.findByStatusAndPickedUpForPaymentFalse(ReimbursementClaimStatus.APPROVED_BY_FINANCE)
                : medicalClaimRepository.findAll(medicalScope.and(medicalReady));
        for (MedicalClaim c : medicalClaims) {
            items.add(new PaymentReadyItemResponse("MEDICAL_REIMBURSEMENT", c.getId(), c.getEmployee().getId(),
                    c.getEmployee().getEmployeeCode(), c.getEmployee().getFullName(),
                    c.getTotalAllowedAmount() != null ? c.getTotalAllowedAmount() : c.getTotalClaimedAmount(),
                    c.getClaimNumber(), c.getStatus().name(),
                    ArrearBillService.isSalaryBatchEligible(c.getEmployee()), c.getPaymentChannel() == null ? null : c.getPaymentChannel().name()));
        }
        return items;
    }

    /**
     * Resolves the payment channel for a finance-approved TA/DA claim. SUPPLEMENTARY_BILL creates a
     * ClaimSupplementaryBill now and locks the claim (pickedUpForPayment=true) - the only mutation
     * this workspace makes to tada_claims for that channel. SALARY_BATCH only marks the channel; the
     * claim stays queryable (pickedUpForPayment stays false) until PayrollBatchComputationService
     * actually sweeps it into a batch for that employee. An inactive employee can never be routed to
     * SALARY_BATCH, enforced here regardless of what the caller requested.
     */
    @Transactional
    public TadaClaim decideTadaClaimChannel(Long claimId, PaymentChannel requestedChannel, Long actorEmployeeId) {
        TadaClaim claim = tadaClaimRepository.findById(claimId).orElseThrow(() -> rule("TADA_CLAIM_NOT_FOUND"));
        if (claim.getStatus() != ReimbursementClaimStatus.APPROVED_BY_FINANCE) {
            throw rule("TADA_CLAIM_NOT_PAYMENT_READY");
        }
        if (claim.isPickedUpForPayment() || claim.getPaymentChannel() != null) {
            throw rule("TADA_CLAIM_ALREADY_PICKED_UP");
        }
        PaymentChannel channel = resolveChannel(claim.getEmployee(), requestedChannel);
        if (channel == PaymentChannel.SUPPLEMENTARY_BILL) {
            BigDecimal amount = claim.getOutOfPocketAllowed() != null ? claim.getOutOfPocketAllowed() : claim.getOutOfPocketClaimed();
            claimSupplementaryBillService.createFor(ClaimSupplementaryBill.TADA_REIMBURSEMENT,
                    claim.getId(), claim.getClaimNumber(), claim.getEmployee(), amount, actor(actorEmployeeId));
            claim.setPickedUpForPayment(true);
        }
        claim.setPaymentChannel(channel);
        return claim;
    }

    /**
     * Same resolution as {@link #decideTadaClaimChannel} for a finance-approved Medical claim.
     *
     * <p><b>Part A independent verification fix</b>: this used a plain {@code findById} (no lock),
     * so two concurrent callers could both read {@code pickedUpForPayment=false}/{@code
     * paymentChannel=null} before either committed and both proceed - e.g. one choosing
     * SALARY_BATCH and the other SUPPLEMENTARY_BILL for the same claim, leaving it in an
     * inconsistent state (a supplementary bill reserved, but paymentChannel overwritten to
     * SALARY_BATCH by a last-write-wins race). {@code findByIdForUpdate} closes that window: the
     * loser blocks until the winner commits, then re-reads the now-mutated row and cleanly hits
     * the "already picked up" guard below instead of racing it.
     */
    @Transactional
    public MedicalClaim decideMedicalClaimChannel(Long claimId, PaymentChannel requestedChannel, Long actorEmployeeId) {
        MedicalClaim claim = medicalClaimRepository.findByIdForUpdate(claimId).orElseThrow(() -> rule("MEDICAL_CLAIM_NOT_FOUND"));
        if (claim.getStatus() != ReimbursementClaimStatus.APPROVED_BY_FINANCE) {
            throw rule("MEDICAL_CLAIM_NOT_PAYMENT_READY");
        }
        if (claim.isPickedUpForPayment() || claim.getPaymentChannel() != null) {
            throw rule("MEDICAL_CLAIM_ALREADY_PICKED_UP");
        }
        // MED-7: Finance sanction alone never makes a medical bill payment-ready - both Director
        // Finance concurrence and Managing Director approval must be recorded for the CURRENT
        // sanction first (MedicalClaimAuthorityGateService). Enforced here in every payment route,
        // including this one; the payroll sweep enforces the same gate via its own repository query.
        if (!claim.isPaymentReadyFromAuthorityGate()) {
            throw rule("MEDICAL_CLAIM_REQUIRES_DF_MD_APPROVAL");
        }
        PaymentChannel channel = resolveChannel(claim.getEmployee(), requestedChannel);
        if (channel == PaymentChannel.SUPPLEMENTARY_BILL) {
            BigDecimal amount = claim.getTotalAllowedAmount() != null ? claim.getTotalAllowedAmount() : claim.getTotalClaimedAmount();
            claimSupplementaryBillService.createFor(ClaimSupplementaryBill.MEDICAL_REIMBURSEMENT,
                    claim.getId(), claim.getClaimNumber(), claim.getEmployee(), amount, actor(actorEmployeeId));
            claim.setPickedUpForPayment(true);
        }
        claim.setPaymentChannel(channel);
        return claim;
    }

    /**
     * Closes the CEA inactive-employee payment gap: {@code findPendingPayrollDisbursement} (and the
     * sweep that calls it) only ever runs for {@code EmployeeStatus.ACTIVE} employees, so a
     * BILL_PASSED claim for someone who has since separated was never picked up by anything - it sat
     * with {@code payrollProcessed=false} indefinitely. Mirrors {@link #decideTadaClaimChannel}/
     * {@link #decideMedicalClaimChannel} exactly: an active employee stays on the salary-batch sweep
     * (nothing to do here but reject a SUPPLEMENTARY_BILL request), an inactive one gets a
     * {@link ClaimSupplementaryBill} created now (idempotent on sourceType:sourceId) and is marked
     * {@code payrollProcessed=true} so the (still-inactive-employee-only) sweep path can never pick it
     * up a second time - the same "picked up for payment" semantics {@code pickedUpForPayment} carries
     * for TA/DA and Medical, there being no separate boolean on this entity. {@code claimStatus} is
     * deliberately left at BILL_PASSED here (not advanced to DISBURSED) since routing to a
     * supplementary bill is not itself confirmed payment - matching how TA/DA and Medical pickup also
     * leave their own {@code status} untouched at this step.
     */
    @Transactional
    public EmployeeCeaClaim decideCeaClaimChannel(Long claimId, PaymentChannel requestedChannel, Long actorEmployeeId) {
        EmployeeCeaClaim claim = ceaClaimRepository.findByIdForUpdate(claimId).orElseThrow(() -> rule("CEA_CLAIM_NOT_FOUND"));
        if (claim.getClaimStatus() != CeaClaimStatus.BILL_PASSED) {
            throw rule("CEA_CLAIM_NOT_PAYMENT_READY");
        }
        if (claim.isPayrollProcessed()) {
            throw rule("CEA_CLAIM_ALREADY_PICKED_UP");
        }
        PaymentChannel channel = resolveChannel(claim.getEmployee(), requestedChannel);
        if (channel == PaymentChannel.SUPPLEMENTARY_BILL) {
            BigDecimal amount = claim.getPassedAmount() != null ? claim.getPassedAmount() : claim.getAdmissibleAmount();
            claimSupplementaryBillService.createFor(ClaimSupplementaryBill.CEA_REIMBURSEMENT,
                    claim.getId(), claim.getBillNo(), claim.getEmployee(), amount, actor(actorEmployeeId));
            claim.setPayrollProcessed(true);
        }
        return claim;
    }

    private PaymentChannel resolveChannel(Employee employee, PaymentChannel requestedChannel) {
        if (!ArrearBillService.isSalaryBatchEligible(employee)) {
            if (requestedChannel == PaymentChannel.SALARY_BATCH) {
                throw rule("INACTIVE_EMPLOYEE_REQUIRES_SUPPLEMENTARY_BILL");
            }
            return PaymentChannel.SUPPLEMENTARY_BILL;
        }
        return requestedChannel == null ? PaymentChannel.SUPPLEMENTARY_BILL : requestedChannel;
    }

    private Employee actor(Long id) {
        if (id == null) {
            throw rule("ACTOR_EMPLOYEE_REQUIRED");
        }
        return employeeRepository.findById(id).orElseThrow(() -> rule("EMPLOYEE_NOT_FOUND"));
    }

    private BusinessRuleViolationException rule(String code) {
        return new BusinessRuleViolationException(code);
    }
}
