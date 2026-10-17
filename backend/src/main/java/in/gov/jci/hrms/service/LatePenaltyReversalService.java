package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.DailyAttendanceRepository;
import in.gov.jci.hrms.repository.LeaveBalanceRepository;
import in.gov.jci.hrms.repository.LeaveLedgerEntryRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

/**
 * The ONE place an automatic late-attendance leave penalty (AttendanceLeaveDeductionService, source AUTO_LATE_DEDUCTION) is neutralised.
 * The original debit is never updated or deleted: a linked, immutable +0.5 ledger entry (reversal_of_entry_id -> original, single-use through
 * uq_leave_ledger_reversal_once) restores the balance and carries the actor, approver, reason, attendance event, request reference and the
 * before / after balance. Every path - approved condonation, administrative correction, and the punch-correction regularization approval -
 * goes through here, so idempotency and concurrency are decided in exactly one place: the original debit row is locked, then the leave balance
 * row, and a second attempt finds the reversal already posted.
 *
 * Payroll: the statutory Payroll engine does not read the leave ledger, and a CL/EL reversal has no salary effect, so no finalized payroll is touched.
 * A penalty that fell to LWP (CL and EL exhausted) is a salary matter - reversing it needs a payroll correction / arrear, so condonation and
 * administrative correction refuse it (LWP_PENALTY_REQUIRES_PAYROLL_CORRECTION) instead of silently rewriting a paid month.
 */
@Service
public class LatePenaltyReversalService {
    public static final BigDecimal AMOUNT = new BigDecimal("0.5");
    public static final String CATEGORY = "LATE_PENALTY_REVERSAL";

    public enum Origin { CONDONATION, ADMIN_CORRECTION, REGULARIZATION, MONTHLY_CONDONATION }

    private final LeaveLedgerEntryRepository ledger;
    private final LeaveBalanceRepository balances;
    private final DailyAttendanceRepository attendance;

    public LatePenaltyReversalService(LeaveLedgerEntryRepository ledger, LeaveBalanceRepository balances, DailyAttendanceRepository attendance) {
        this.ledger = ledger;
        this.balances = balances;
        this.attendance = attendance;
    }

    /** The automatic debit of an attendance day, or null when no late penalty was ever debited for it. */
    @Transactional(readOnly = true)
    public LeaveLedgerEntry originalDebitFor(Long dailyAttendanceId) {
        return ledger.findByRelatedDailyAttendanceIdAndSource(dailyAttendanceId, LeaveLedgerSource.AUTO_LATE_DEDUCTION).orElse(null);
    }

    /**
     * Posts the linked reversal of {@code originalDebitId}. Must run inside the caller's transaction so the request decision and the ledger entry commit
     * (or roll back) together. Throws PENALTY_ALREADY_REVERSED when a reversal already exists - callers that are idempotent by design (regularization)
     * check {@link #isReversed} first.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public LeaveLedgerEntry reverse(Long originalDebitId, Origin origin, Employee actor, Employee approver, Long requestId, String reason) {
        LeaveLedgerEntry original = ledger.lockRow(originalDebitId).flatMap(ledger::findById)
                .orElseThrow(() -> new BusinessRuleViolationException("PENALTY_NOT_FOUND: no such ledger entry " + originalDebitId));
        if (original.getSource() != LeaveLedgerSource.AUTO_LATE_DEDUCTION || original.getRelatedDailyAttendance() == null
                || original.getDeltaDays().compareTo(AMOUNT.negate()) != 0) {
            throw new BusinessRuleViolationException("NOT_A_LATE_ATTENDANCE_PENALTY: ledger entry " + originalDebitId + " is not an automatic late-attendance debit");
        }
        if (ledger.existsByReversalOfId(original.getId())) {
            throw new BusinessRuleViolationException("PENALTY_ALREADY_REVERSED: the penalty in ledger entry " + original.getId() + " has already been reversed");
        }
        DailyAttendance day = attendance.findById(original.getRelatedDailyAttendance().getId())
                .orElseThrow(() -> new BusinessRuleViolationException("PENALTY_ATTENDANCE_MISSING: the attendance event of the penalty is missing"));
        LeaveType type = original.getLeaveType();
        boolean lwp = "LWP".equalsIgnoreCase(type.getCode());
        if (lwp) {
            throw new BusinessRuleViolationException("PAYROLL_CORRECTION_REQUIRED (LWP_PENALTY_REQUIRES_PAYROLL_CORRECTION): this penalty fell to Leave Without Pay (CL and EL were exhausted); reversing it affects salary and must go through a payroll correction, not a leave-ledger reversal");
        }

        BigDecimal pre = null, post = null;
        if (!lwp) {
            LeaveBalance balance = balances.findForUpdate(original.getEmployee().getId(), type.getId(), day.getAttendanceDate().getYear())
                    .orElseThrow(() -> new BusinessRuleViolationException("PENALTY_BALANCE_MISSING: the " + type.getCode() + " balance the penalty was debited from no longer exists"));
            pre = balance.getCreditedDays().subtract(balance.getUsedDays());
            balance.setUsedDays(balance.getUsedDays().subtract(AMOUNT).max(BigDecimal.ZERO));
            balances.saveAndFlush(balance);
            post = balance.getCreditedDays().subtract(balance.getUsedDays());
        }

        String text = (reason == null ? "" : reason.trim());
        String description = "Reversal of automatic late-attendance " + type.getCode() + " penalty (ledger #" + original.getId() + ", " + day.getAttendanceDate() + ")"
                + (text.isEmpty() ? "" : ": " + text);
        LeaveLedgerEntry reversal = new LeaveLedgerEntry(original.getEmployee(), type, day.getAttendanceDate(), AMOUNT,
                description.length() > 255 ? description.substring(0, 252) + "..." : description, LeaveLedgerSource.ATTENDANCE_PENALTY_REFUND);
        reversal.setReversalOf(original);
        reversal.setRelatedDailyAttendance(day);
        reversal.setTransactionCategory(CATEGORY);
        reversal.setPreBalance(pre);
        reversal.setPostBalance(post);
        reversal.setActorEmployee(actor);
        reversal.setApproverEmployee(approver);
        reversal.setSanctionReference(origin == Origin.REGULARIZATION ? "ATTENDANCE-REGULARIZATION/DEBIT-" + original.getId()
                : origin == Origin.MONTHLY_CONDONATION ? "LATE-CONDONATION-MONTHLY/CASE-" + requestId
                : requestId != null ? "LATE-PENALTY-CONDONATION/REQ-" + requestId : "LATE-PENALTY-ADMIN-CORRECTION/DEBIT-" + original.getId());
        LeaveLedgerEntry saved = ledger.saveAndFlush(reversal);

        day.setAutoPenaltyDebited(false);
        attendance.saveAndFlush(day);
        return saved;
    }

    @Transactional(readOnly = true)
    public boolean isReversed(Long originalDebitId) {
        return ledger.existsByReversalOfId(originalDebitId);
    }

    /** V115 NET outcome for the day: the penalty fell to Leave Without Pay and no reversal exists. (A CL/EL debit, or a reversed penalty, never costs pay.) */
    public boolean lwpPenaltyStands(Long dailyAttendanceId) {
        if (dailyAttendanceId == null) {
            return false;
        }
        LeaveLedgerEntry original = originalDebitFor(dailyAttendanceId);
        return original != null && original.getLeaveType() != null && "LWP".equalsIgnoreCase(original.getLeaveType().getCode()) && !isReversed(original.getId());
    }
}
