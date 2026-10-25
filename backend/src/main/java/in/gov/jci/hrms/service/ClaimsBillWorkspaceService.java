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
        List<PaymentReadyItemResponse> items = new ArrayList<>();
        for (EmployeeCeaClaim c : ceaClaimRepository.findByClaimStatusAndPayrollProcessedFalse(CeaClaimStatus.BILL_PASSED)) {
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
        for (MedicalClaim c : medicalClaimRepository.findByStatusAndPickedUpForPaymentFalse(ReimbursementClaimStatus.APPROVED_BY_FINANCE)) {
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
