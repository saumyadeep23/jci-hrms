package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.exception.TerminalLeaveBalanceChangedException;
import in.gov.jci.hrms.repository.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

/**
 * Terminal EL/HPL Leave Account verification + stale-snapshot protection.
 *
 * <p>The frozen candidate (a DRAFT TerminalSettlement row) records the statutory ledger boundary at generation: the highest posted EL/HPL
 * ledger id plus the EL and HPL projection versions ({@code @Version}, bumped by every reservation/release/debit/credit). Verification and
 * final approval both re-read that boundary while holding the EL then HPL projection locks (fixed order), so any statutory movement in between
 * is detected; a stale verification is revoked (kept as immutable history) and a refreshed candidate + re-verification is required.
 */
@Service
@Transactional(readOnly = true)
public class TerminalLeaveVerificationService {
    public record Boundary(Long ledgerEntryId, Long elVersion, Long hplVersion) {}
    private static final String EL = "EL", HPL = "HPL";

    private final TerminalLeaveVerificationCertificateRepository certificates;
    private final TerminalSettlementRepository settlements;
    private final LeaveTypeRepository leaveTypes;
    private final LeaveBalanceRepository balances;
    private final LeaveLedgerEntryRepository ledger;
    private final EmployeeRepository employees;
    private final LeaveFinancialEventRepository events;
    private final EmployeeServiceBookRepository serviceBook;
    private SupplementaryDisbursementService supplementary;
    private SupplementaryDisbursementRepository supplementaryRepository;
    @org.springframework.beans.factory.annotation.Autowired void setSupplementary(SupplementaryDisbursementService s, SupplementaryDisbursementRepository r) { this.supplementary = s; this.supplementaryRepository = r; }

    /** REQUIRES_BUSINESS_CONFIRMATION: which designations are competent to verify a Leave Account is not confirmed. Empty = no rank enforced and the certificate records that. */
    @Value("${hrms.leave.terminal.competent-verifier-designations:}") private String competentDesignations = "";

    public TerminalLeaveVerificationService(TerminalLeaveVerificationCertificateRepository certificates, TerminalSettlementRepository settlements, LeaveTypeRepository leaveTypes,
                                            LeaveBalanceRepository balances, LeaveLedgerEntryRepository ledger, EmployeeRepository employees,
                                            LeaveFinancialEventRepository events, EmployeeServiceBookRepository serviceBook) {
        this.certificates = certificates; this.settlements = settlements; this.leaveTypes = leaveTypes; this.balances = balances;
        this.ledger = ledger; this.employees = employees; this.events = events; this.serviceBook = serviceBook;
    }

    /** Certificate history of a settlement (immutable rows; revoked ones kept). */
    public java.util.List<TerminalLeaveVerificationCertificate> certificates(Long settlementId) { return certificates.findBySettlementIdOrderByIdAsc(settlementId); }

    /** Unlocked read, used when the candidate is generated. */
    public Boundary currentBoundary(Long employeeId, int year) { return read(employeeId, year, false); }

    private Boundary read(Long employeeId, int year, boolean lock) {
        LeaveType el = leaveTypes.findByCode(EL).orElseThrow(() -> new MasterDataNotFoundException("LeaveType", EL));
        LeaveType hpl = leaveTypes.findByCode(HPL).orElseThrow(() -> new MasterDataNotFoundException("LeaveType", HPL));
        // deterministic order: EL projection, then HPL projection
        Long elVersion = (lock ? balances.findForUpdate(employeeId, el.getId(), year) : balances.findByEmployeeIdAndLeaveTypeIdAndYear(employeeId, el.getId(), year))
                .map(LeaveBalance::getProjectionVersion).orElse(null);
        Long hplVersion = (lock ? balances.findForUpdate(employeeId, hpl.getId(), year) : balances.findByEmployeeIdAndLeaveTypeIdAndYear(employeeId, hpl.getId(), year))
                .map(LeaveBalance::getProjectionVersion).orElse(null);
        return new Boundary(ledger.maxEntryId(employeeId, List.of(el.getId(), hpl.getId())), elVersion, hplVersion);
    }
    private static Boundary of(TerminalSettlement s) { return new Boundary(s.getBoundaryLedgerEntryId(), s.getBoundaryElVersion(), s.getBoundaryHplVersion()); }
    private static Boundary of(TerminalLeaveVerificationCertificate c) { return new Boundary(c.getBoundaryLedgerEntryId(), c.getBoundaryElVersion(), c.getBoundaryHplVersion()); }

    /** Idempotent: a retry by the same verifier returns the live certificate. */
    @Transactional(noRollbackFor = TerminalLeaveBalanceChangedException.class)
    public TerminalLeaveVerificationCertificate verify(Long settlementId, Long verifierEmployeeId, String remarks) {
        if (verifierEmployeeId == null) throw rule("ACTOR_EMPLOYEE_REQUIRED");
        TerminalSettlement s = settlements.findForUpdate(settlementId).orElseThrow(() -> new MasterDataNotFoundException("TerminalSettlement", settlementId));
        if (s.getStatus() != TerminalSettlementStatus.DRAFT && s.getStatus() != TerminalSettlementStatus.AUDITED) throw rule("TERMINAL_SETTLEMENT_ALREADY_APPROVED");
        var live = certificates.findFirstBySettlementIdAndStatusInOrderByIdDesc(settlementId, Set.of(TerminalLeaveVerificationCertificate.Status.VERIFIED));
        if (live.isPresent()) return live.get();
        if (verifierEmployeeId.equals(s.getEmployee().getId()) || (s.getPreparedBy() != null && verifierEmployeeId.equals(s.getPreparedBy().getId()))) throw rule("FINANCIAL_APPROVAL_CONFLICT");
        Employee verifier = employees.findById(verifierEmployeeId).orElseThrow(() -> rule("EMPLOYEE_NOT_FOUND"));
        String designation = verifier.getDesignation() != null ? verifier.getDesignation().getTitle() : null;
        String rule = "REQUIRES_BUSINESS_CONFIRMATION";
        if (!competentDesignations.isBlank()) {
            if (designation == null || Arrays.stream(competentDesignations.split(",")).map(String::trim).noneMatch(designation::equalsIgnoreCase)) throw rule("TERMINAL_LEAVE_VERIFIER_NOT_COMPETENT");
            rule = "CONFIGURED";
        }
        if (s.getBoundaryLedgerEntryId() == null) throw new TerminalLeaveBalanceChangedException("candidate has no frozen statutory ledger boundary; generate a refreshed candidate");
        Boundary now = read(s.getEmployee().getId(), s.getSeparationDate().getYear(), true);
        if (!now.equals(of(s))) throw new TerminalLeaveBalanceChangedException("statutory EL/HPL moved after the candidate was frozen; generate a refreshed candidate");
        return certificates.saveAndFlush(new TerminalLeaveVerificationCertificate(s, s.getBoundaryLedgerEntryId(), s.getBoundaryElVersion(), s.getBoundaryHplVersion(),
                s.getElBalanceAtRetirement(), s.getHplBalanceAtRetirement(), s.getElDaysEncashed(), s.getHplDaysEncashed(), verifier, null, designation, rule, remarks));
    }

    /**
     * Called from the approval transaction (which must also declare noRollbackFor): locks EL then HPL, requires a live VERIFIED certificate and an
     * unchanged boundary; a stale certificate is revoked and refused.
     */
    @Transactional(noRollbackFor = TerminalLeaveBalanceChangedException.class)
    public TerminalLeaveVerificationCertificate requireValidVerification(TerminalSettlement s) {
        var cert = certificates.findFirstBySettlementIdAndStatusInOrderByIdDesc(s.getId(), Set.of(TerminalLeaveVerificationCertificate.Status.VERIFIED));
        if (cert.isEmpty()) throw rule("TERMINAL_LEAVE_VERIFICATION_REQUIRED");
        TerminalLeaveVerificationCertificate c = cert.get();
        Boundary now = read(s.getEmployee().getId(), s.getSeparationDate().getYear(), true);
        if (!now.equals(of(c))) {
            c.revoke("STALE: statutory EL/HPL changed after verification");
            certificates.saveAndFlush(c);
            throw new TerminalLeaveBalanceChangedException("statutory EL/HPL changed after verification; the verification was revoked - refresh the candidate and re-verify");
        }
        return c;
    }

    @Transactional public void consume(TerminalLeaveVerificationCertificate c) { c.consume(); certificates.saveAndFlush(c); }

    /** Original terminal payable identity (unique per settlement) + Service Book entry, exactly once. */
    @Transactional
    public void postApprovalTrace(TerminalSettlement s, LeaveLedgerEntry elDebit, LeaveLedgerEntry hplDebit, TerminalLeaveVerificationCertificate cert, Employee approver) {
        LocalDate today = LocalDate.now();
        LeaveFinancialEvent event = events.findBySourceTypeAndSourceIdAndEventKindAndStatusNot("TERMINAL_SETTLEMENT", s.getId(), "TERMINAL_SETTLEMENT_PAYABLE", LeaveFinancialEventStatus.REVERSED)
                .orElseGet(() -> events.saveAndFlush(new LeaveFinancialEvent(s.getEmployee(), "TERMINAL_SETTLEMENT", s.getId(), "TERMINAL_SETTLEMENT_PAYABLE",
                        s.getTotalLeaveEncashment(), today, today.getYear(), today.getMonthValue(), "Terminal EL/HPL encashment - settlement " + s.getId(), approver)));
        EmployeeServiceBook sb = new EmployeeServiceBook(s.getEmployee(), s.getSeparationDate(), CareerEventType.EARNED_LEAVE_ENCASHABLE.name());
        sb.setOrderNumber("TSE-" + s.getId());
        sb.setOrderDate(today);
        sb.setBasicPay(s.getLastBasicPay());
        sb.setDaRate(s.getDaRatePercentage());
        sb.setGrossAmount(s.getTotalLeaveEncashment());
        sb.setEventDescription("Terminal Leave Encashment (" + s.getSeparationType() + ")");
        sb.setRemarks(String.format("Terminal encashment on %s effective %s: EL %s days + HPL %s days (aggregate <= 300), EL Rs.%s + HPL Rs.%s = Rs.%s. Leave Account verification certificate %d "
                        + "(ledger boundary %s, verifier %s), approved by employee %s. Statutory ledger entries: EL %s, HPL %s.",
                s.getSeparationType(), s.getSeparationDate(), s.getElDaysEncashed(), s.getHplDaysEncashed(), s.getLeaveEncashmentElAmount(), s.getLeaveEncashmentHplAmount(),
                s.getTotalLeaveEncashment(), cert.getId(), cert.getBoundaryLedgerEntryId(), cert.getVerifier().getId(), approver.getId(),
                elDebit != null ? elDebit.getId() : "none", hplDebit != null ? hplDebit.getId() : "none"));
        sb.setMigrated(false);
        LeaveLedgerEntry anchor = elDebit != null ? elDebit : hplDebit;
        sb.linkLeaveSource(LeaveFinancialRevision.TERMINAL, s.getId(), anchor != null ? anchor.getId() : null, event.getId(), null);
        sb = serviceBook.saveAndFlush(sb);
        s.recordApproval(approver, elDebit != null ? elDebit.getId() : null, hplDebit != null ? hplDebit.getId() : null, event.getId(), sb.getId());
        // CONFIRMED routing: a terminal leave settlement is ALWAYS paid by supplementary disbursement (never salary payroll). Bank details were validated at approval.
        if (s.getTotalLeaveEncashment() != null && s.getTotalLeaveEncashment().signum() > 0) {
            supplementary.createFor(SupplementaryDisbursement.TERMINAL_SETTLEMENT, s.getId(), "TSE-" + s.getId(), event, s.getEmployee(), s.getTotalLeaveEncashment(), approver, true);
        }
    }

    @Transactional
    public void markPayableDisbursed(TerminalSettlement s) {
        events.findBySourceTypeAndSourceIdAndEventKindAndStatusNot("TERMINAL_SETTLEMENT", s.getId(), "TERMINAL_SETTLEMENT_PAYABLE", LeaveFinancialEventStatus.REVERSED)
                .ifPresent(e -> { if (e.getStatus() != LeaveFinancialEventStatus.DISBURSED) e.markDisbursed(); });
    }
    /** disburse() precondition: the leave portion is paid through its supplementary disbursement (PAID). No leave amount (zero) needs none. */
    @Transactional
    public void requireLeaveDisbursementPaid(TerminalSettlement s) {
        var rows = supplementaryRepository.findBySourceTypeAndSourceId(SupplementaryDisbursement.TERMINAL_SETTLEMENT, s.getId()).stream()
                .filter(d -> d.getStatus() != SupplementaryDisbursement.Status.REVERSED && d.getStatus() != SupplementaryDisbursement.Status.CANCELLED).toList();
        if (rows.isEmpty()) { if (s.getTotalLeaveEncashment() != null && s.getTotalLeaveEncashment().signum() > 0) throw rule("SUPPLEMENTARY_DISBURSEMENT_NOT_PAID"); return; }
        if (rows.stream().noneMatch(d -> d.getStatus() == SupplementaryDisbursement.Status.PAID)) throw rule("SUPPLEMENTARY_DISBURSEMENT_NOT_PAID");
    }

    /** Settlement reversal: the (unpaid) supplementary disbursement is reversed with a correction reference; a paid one blocks the reversal. */
    @Transactional
    public void reverseSupplementary(TerminalSettlement s, String reason, Long actorId) {
        for (SupplementaryDisbursement d : supplementaryRepository.findBySourceTypeAndSourceId(SupplementaryDisbursement.TERMINAL_SETTLEMENT, s.getId())) {
            if (d.getStatus() != SupplementaryDisbursement.Status.REVERSED) supplementary.reverse(d.getId(), "settlement " + s.getId() + " reversed: " + reason, actorId);
        }
    }

    @Transactional
    public void reversePayable(TerminalSettlement s) {
        events.findBySourceTypeAndSourceIdAndEventKindAndStatusNot("TERMINAL_SETTLEMENT", s.getId(), "TERMINAL_SETTLEMENT_PAYABLE", LeaveFinancialEventStatus.REVERSED).ifPresent(LeaveFinancialEvent::markReversed);
    }

    private BusinessRuleViolationException rule(String code) { return new BusinessRuleViolationException(code); }
}
