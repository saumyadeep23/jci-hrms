package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.ClaimSupplementaryBill;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.ClaimSupplementaryBillRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;

/**
 * Employee Claims &amp; Bill Workspace's supplementary-bill lifecycle for TA/DA, Medical, CEA-correction
 * and Arrear Bill Ledger payments (see {@link in.gov.jci.hrms.entity.ClaimSupplementaryBill}).
 * HR Bill (maker) prepares and verifies payee details; Finance/Disbursement (checker) authorizes,
 * marks paid/failed, and reverses - enforced at the controller layer via DISBURSEMENT_* permissions,
 * never here, matching {@code SupplementaryDisbursementService}'s split.
 */
@Service
@Transactional(readOnly = true)
public class ClaimSupplementaryBillService {

    private final ClaimSupplementaryBillRepository repository;
    private final EmployeeRepository employees;

    public ClaimSupplementaryBillService(ClaimSupplementaryBillRepository repository, EmployeeRepository employees) {
        this.repository = repository;
        this.employees = employees;
    }

    /** Idempotent: the same (sourceType, sourceId) returns the existing live row rather than creating a duplicate. */
    @Transactional
    public ClaimSupplementaryBill createFor(String sourceType, Long sourceId, String sourceReference,
                                             Employee payee, BigDecimal amount, Employee maker) {
        String key = sourceType + ":" + sourceId;
        var existing = repository.findByIdempotencyKey(key);
        if (existing.isPresent()) {
            return existing.get();
        }
        if (amount == null || amount.signum() <= 0) {
            throw rule("CLAIM_SUPPLEMENTARY_AMOUNT_REQUIRED");
        }
        return repository.saveAndFlush(new ClaimSupplementaryBill(key, sourceType, sourceId, sourceReference, payee, amount, maker));
    }

    @Transactional
    public ClaimSupplementaryBill verifyPayee(Long id, Long actorId) {
        ClaimSupplementaryBill bill = lock(id);
        if(bill.isDeceasedPayment() || bill.getParentBillId()!=null || bill.isRecipientSplit())throw rule("USE_REMITTANCE_RECIPIENT_VERIFICATION");
        Employee actor = actor(actorId);
        if (bill.getStatus() != ClaimSupplementaryBill.Status.PENDING_AUTHORIZATION) {
            throw rule("CLAIM_SUPPLEMENTARY_ALREADY_PROCESSED");
        }
        if (!bill.isPayeeVerified()) {
            bill.verifyPayee(actor);
        }
        return bill;
    }

    /** Maker != authorizer; payee details must already be verified. A retry by the same authorizer is a no-op. */
    @Transactional
    public ClaimSupplementaryBill authorize(Long id, Long actorId) {
        ClaimSupplementaryBill bill = lock(id);
        Employee actor = actor(actorId);
        if (bill.getStatus() == ClaimSupplementaryBill.Status.AUTHORIZED || bill.getStatus() == ClaimSupplementaryBill.Status.PAID) {
            if (bill.getAuthorizer() != null && bill.getAuthorizer().getId().equals(actorId)) {
                return bill;
            }
            throw rule("CLAIM_SUPPLEMENTARY_ALREADY_PROCESSED");
        }
        if (bill.getStatus() != ClaimSupplementaryBill.Status.PENDING_AUTHORIZATION && bill.getStatus() != ClaimSupplementaryBill.Status.FAILED) {
            throw rule("CLAIM_SUPPLEMENTARY_NOT_AUTHORIZABLE");
        }
        if (actorId.equals(bill.getPaymentPreparer().getId())) {
            throw rule("FINANCIAL_APPROVAL_CONFLICT");
        }
        if (!bill.isPayeeVerified()) {
            throw rule("PAYEE_PAYMENT_DETAILS_REQUIRE_VERIFICATION");
        }
        bill.authorize(actor);
        return bill;
    }

    /** Idempotent on the payment reference. */
    @Transactional
    public ClaimSupplementaryBill markPaid(Long id, String reference, LocalDate paymentDate, Long actorId) {
        if (reference == null || reference.isBlank() || paymentDate == null) {
            throw rule("PAYMENT_REFERENCE_REQUIRED");
        }
        ClaimSupplementaryBill bill = lock(id);
        Employee actor = actor(actorId);
        if (bill.getStatus() == ClaimSupplementaryBill.Status.PAID) {
            if (reference.equals(bill.getPaymentReference())) {
                return bill;
            }
            throw rule("CLAIM_SUPPLEMENTARY_ALREADY_PAID");
        }
        if (bill.getStatus() != ClaimSupplementaryBill.Status.AUTHORIZED) {
            throw rule("CLAIM_SUPPLEMENTARY_NOT_AUTHORIZED");
        }
        if (actorId.equals(bill.getPaymentPreparer().getId())) {
            throw rule("FINANCIAL_APPROVAL_CONFLICT");
        }
        bill.paid(actor, reference, paymentDate);
        if(bill.getParentBillId()!=null){
            var parent=lock(bill.getParentBillId());
            var recipients=repository.findByParentBillIdOrderByIdAsc(parent.getId()).stream().filter(r->r.getStatus()!=ClaimSupplementaryBill.Status.REVERSED && r.getStatus()!=ClaimSupplementaryBill.Status.CANCELLED).toList();
            if(!recipients.isEmpty() && recipients.stream().allMatch(r->r.getStatus()==ClaimSupplementaryBill.Status.PAID)
                    && recipients.stream().map(ClaimSupplementaryBill::getAmount).reduce(BigDecimal.ZERO,BigDecimal::add).compareTo(parent.getAmount())==0)
                parent.paid(actor,"RECIPIENT-PAYMENTS:"+parent.getId(),paymentDate);
        }
        return bill;
    }

    @Transactional
    public ClaimSupplementaryBill markFailed(Long id, String reason, Long actorId) {
        ClaimSupplementaryBill bill = lock(id);
        actor(actorId);
        if (bill.getStatus() == ClaimSupplementaryBill.Status.FAILED) {
            return bill;
        }
        if (bill.getStatus() != ClaimSupplementaryBill.Status.AUTHORIZED) {
            throw rule("CLAIM_SUPPLEMENTARY_NOT_AUTHORIZED");
        }
        bill.failed(reason == null || reason.isBlank() ? "payment failed" : reason);
        return bill;
    }

    @Transactional
    public ClaimSupplementaryBill reverse(Long id, String correctionReference, Long actorId) {
        ClaimSupplementaryBill bill = lock(id);
        actor(actorId);
        if (bill.getStatus() == ClaimSupplementaryBill.Status.REVERSED) {
            return bill;
        }
        if (bill.getStatus() == ClaimSupplementaryBill.Status.PAID) {
            throw rule("CLAIM_SUPPLEMENTARY_PAID_REVERSAL_REQUIRES_FINANCIAL_RECOVERY");
        }
        if (correctionReference == null || correctionReference.isBlank()) {
            throw rule("CORRECTION_REFERENCE_REQUIRED");
        }
        bill.reverse(correctionReference);
        return bill;
    }

    public List<ClaimSupplementaryBill> list(Collection<ClaimSupplementaryBill.Status> statuses) {
        return repository.findByStatusInOrderByIdDesc(statuses == null || statuses.isEmpty()
                ? EnumSet.allOf(ClaimSupplementaryBill.Status.class) : statuses);
    }

    public List<ClaimSupplementaryBill> list(Collection<ClaimSupplementaryBill.Status> statuses,
            org.springframework.data.jpa.domain.Specification<ClaimSupplementaryBill> scope) {
        Collection<ClaimSupplementaryBill.Status> selected = statuses == null || statuses.isEmpty()
                ? EnumSet.allOf(ClaimSupplementaryBill.Status.class) : statuses;
        return repository.findAll(scope.and((root, query, cb) -> root.get("status").in(selected)),
                org.springframework.data.domain.Sort.by("id").descending());
    }

    private ClaimSupplementaryBill lock(Long id) {
        var initial=repository.findById(id).orElseThrow(() -> rule("CLAIM_SUPPLEMENTARY_NOT_FOUND"));
        if(initial.getParentBillId()!=null)repository.findForUpdate(initial.getParentBillId()).orElseThrow(()->rule("CLAIM_SUPPLEMENTARY_NOT_FOUND"));
        return repository.findForUpdate(id).orElseThrow(() -> rule("CLAIM_SUPPLEMENTARY_NOT_FOUND"));
    }

    private Employee actor(Long id) {
        if (id == null) {
            throw rule("ACTOR_EMPLOYEE_REQUIRED");
        }
        return employees.findById(id).orElseThrow(() -> rule("EMPLOYEE_NOT_FOUND"));
    }

    private BusinessRuleViolationException rule(String code) {
        return new BusinessRuleViolationException(code);
    }
}
