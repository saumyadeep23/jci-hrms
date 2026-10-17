package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.SupplementaryDisbursementRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.Set;

/**
 * Supplementary Disbursement: the payment route for approved leave liabilities of NON-ACTIVE payees (in-service encashment and its arrears) and for
 * terminal leave settlements/arrears. It wraps one approved {@link LeaveFinancialEvent} and NEVER reactivates the employee, reopens the leave account,
 * posts a leave debit, or routes the payee through ordinary salary payroll.
 *
 * <p>Lifecycle: PENDING_AUTHORIZATION -> AUTHORIZED (payee verified, authorizer != maker) -> PAID (reference + date) | FAILED -> (retry) AUTHORIZED;
 * REVERSED carries a correction reference. Creation is idempotent on (source, source id, event).
 */
@Service
@Transactional(readOnly = true)
public class SupplementaryDisbursementService {
    /** Statuses that are paid through ordinary monthly salary payroll. Everything else (RETIRED, RESIGNED, DECEASED, TERMINATED, INACTIVE) is non-active. */
    private static final Set<EmployeeStatus> PAYROLL_ACTIVE = EnumSet.of(EmployeeStatus.ACTIVE, EmployeeStatus.ON_PROBATION, EmployeeStatus.ON_LEAVE, EmployeeStatus.SUSPENDED);

    private final SupplementaryDisbursementRepository repository;
    private final EmployeeRepository employees;
    private LeaveFinancialRevisionService revisionService;

    public SupplementaryDisbursementService(SupplementaryDisbursementRepository repository, EmployeeRepository employees) { this.repository = repository; this.employees = employees; }
    @Autowired void setRevisionService(@Lazy LeaveFinancialRevisionService value) { this.revisionService = value; }

    public static boolean isPayrollActive(Employee e) { return PAYROLL_ACTIVE.contains(e.getStatus()); }

    /** Idempotent: the same (source, event) returns the existing live row. The event leaves the payroll queue (INGESTED) because it is now owned by this route. */
    @Transactional
    public SupplementaryDisbursement createFor(String sourceType, Long sourceId, String sourceReference, LeaveFinancialEvent event, Employee payee,
                                               BigDecimal amount, Employee maker, boolean payeeVerified) {
        String key = sourceType + ":" + sourceId + ":" + event.getId();
        var existing = repository.findByIdempotencyKey(key);
        if (existing.isPresent()) return existing.get();
        if (amount == null || amount.signum() <= 0) throw rule("SUPPLEMENTARY_AMOUNT_REQUIRED");
        if (event.getStatus() == LeaveFinancialEventStatus.PENDING) event.ingestInto(null);
        return repository.saveAndFlush(new SupplementaryDisbursement(key, sourceType, sourceId, sourceReference, event, payee, amount, maker, payeeVerified));
    }

    @Transactional
    public SupplementaryDisbursement verifyPayee(Long id, Long actorId) {
        SupplementaryDisbursement d = lock(id); Employee actor = actor(actorId);
        if (d.getStatus() != SupplementaryDisbursement.Status.PENDING_AUTHORIZATION) throw rule("SUPPLEMENTARY_ALREADY_PROCESSED");
        if (!d.isPayeeVerified()) d.verifyPayee(actor);
        return d;
    }

    /** Maker != authorizer; payee/bank details must be verified. A retry by the same authorizer is a no-op. */
    @Transactional
    public SupplementaryDisbursement authorize(Long id, Long actorId) {
        SupplementaryDisbursement d = lock(id); Employee actor = actor(actorId);
        if (d.getStatus() == SupplementaryDisbursement.Status.AUTHORIZED || d.getStatus() == SupplementaryDisbursement.Status.PAID) {
            if (d.getAuthorizer() != null && d.getAuthorizer().getId().equals(actorId)) return d;
            throw rule("SUPPLEMENTARY_ALREADY_PROCESSED");
        }
        if (d.getStatus() != SupplementaryDisbursement.Status.PENDING_AUTHORIZATION && d.getStatus() != SupplementaryDisbursement.Status.FAILED) throw rule("SUPPLEMENTARY_NOT_AUTHORIZABLE");
        if (actorId.equals(d.getMaker().getId())) throw rule("FINANCIAL_APPROVAL_CONFLICT");
        if (!d.isPayeeVerified()) throw rule("PAYEE_PAYMENT_DETAILS_REQUIRE_VERIFICATION");
        d.authorize(actor);
        return d;
    }

    /** Idempotent on the payment reference. Completes the wrapped payable and, for an arrear, writes the supplementary Service Book entry exactly once. */
    @Transactional
    public SupplementaryDisbursement markPaid(Long id, String reference, LocalDate paymentDate, Long actorId) {
        if (reference == null || reference.isBlank() || paymentDate == null) throw rule("PAYMENT_REFERENCE_REQUIRED");
        SupplementaryDisbursement d = lock(id); Employee actor = actor(actorId);
        if (d.getStatus() == SupplementaryDisbursement.Status.PAID) {
            if (reference.equals(d.getPaymentReference())) return d;
            throw rule("SUPPLEMENTARY_ALREADY_PAID");
        }
        if (d.getStatus() != SupplementaryDisbursement.Status.AUTHORIZED) throw rule("SUPPLEMENTARY_NOT_AUTHORIZED");
        if (actorId.equals(d.getMaker().getId())) throw rule("FINANCIAL_APPROVAL_CONFLICT");
        d.paid(actor, reference, paymentDate);
        if (d.getEvent().getStatus() != LeaveFinancialEventStatus.DISBURSED) d.getEvent().markDisbursed();
        if (revisionService != null) {
            Long sb = revisionService.onEventDisbursed(d.getEvent(), "supplementary disbursement " + reference + " on " + paymentDate);
            if (sb != null) d.linkServiceBook(sb);
        }
        return d;
    }

    @Transactional
    public SupplementaryDisbursement markFailed(Long id, String reason, Long actorId) {
        SupplementaryDisbursement d = lock(id); actor(actorId);
        if (d.getStatus() == SupplementaryDisbursement.Status.FAILED) return d;
        if (d.getStatus() != SupplementaryDisbursement.Status.AUTHORIZED) throw rule("SUPPLEMENTARY_NOT_AUTHORIZED");
        d.failed(reason == null || reason.isBlank() ? "payment failed" : reason);
        return d;
    }

    /** Correction: the row is kept (REVERSED + correction reference), never deleted or edited. A paid arrear needs a separate financial recovery, not this. */
    @Transactional
    public SupplementaryDisbursement reverse(Long id, String correctionReference, Long actorId) {
        SupplementaryDisbursement d = lock(id); actor(actorId);
        if (d.getStatus() == SupplementaryDisbursement.Status.REVERSED) return d;
        if (d.getStatus() == SupplementaryDisbursement.Status.PAID) throw rule("SUPPLEMENTARY_PAID_REVERSAL_REQUIRES_FINANCIAL_RECOVERY");
        if (correctionReference == null || correctionReference.isBlank()) throw rule("CORRECTION_REFERENCE_REQUIRED");
        d.reverse(correctionReference);
        return d;
    }

    public java.util.List<SupplementaryDisbursement> list(java.util.Collection<SupplementaryDisbursement.Status> statuses) {
        return repository.findByStatusInOrderByIdDesc(statuses == null || statuses.isEmpty() ? EnumSet.allOf(SupplementaryDisbursement.Status.class) : statuses);
    }
    public boolean hasPaidInServiceEncashment(Long applicationId) { return repository.findBySourceTypeAndSourceId(SupplementaryDisbursement.IN_SERVICE_ORIGINAL, applicationId).stream().anyMatch(d -> d.getStatus() == SupplementaryDisbursement.Status.PAID); }

    private SupplementaryDisbursement lock(Long id) { return repository.findForUpdate(id).orElseThrow(() -> rule("SUPPLEMENTARY_NOT_FOUND")); }
    private Employee actor(Long id) { if (id == null) throw rule("ACTOR_EMPLOYEE_REQUIRED"); return employees.findById(id).orElseThrow(() -> rule("EMPLOYEE_NOT_FOUND")); }
    private BusinessRuleViolationException rule(String code) { return new BusinessRuleViolationException(code); }
}
