package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.CareerEventType;
import in.gov.jci.hrms.entity.EmployeeServiceBook;
import in.gov.jci.hrms.entity.LeaveApplication;
import in.gov.jci.hrms.repository.EmployeeServiceBookRepository;
import in.gov.jci.hrms.repository.LeaveApplicationRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

/**
 * The single authoritative Leave -> Service Book posting path (Gate C).
 *
 * <p><b>Leave applications</b> - the long-absence categories whose rule sets {@code service_book_event} (Extraordinary, Leave Not Due, Educational, Sabbatical): one entry when
 * the leave is sanctioned, one compensating entry when it is cancelled or converted - never an edit or a delete, and never twice for the same event. The application row is
 * locked first, so two concurrent deliveries of the same payable event serialise and the second sees the first's entry (the unique index {@code uq_service_book_leave_source} remains
 * the database-level backstop). A recalled, unpaid encashment receives a new payable event when it is re-concurred, so its original sanction and compensating reversal remain auditable.
 *
 * <p><b>Financial reversals</b> - the compensating entry of an approved EL encashment or terminal leave settlement that is reversed before payment. The original entry stays
 * visible; the reversal is its own entry with its own source type.
 *
 * <p>Service Book is an employment-history record: nothing here debits, credits or reads a leave balance, and no amount is calculated.
 */
@Service
public class LeaveServiceBookPostingService {
    public static final String SOURCE = "LEAVE_APPLICATION";
    public static final String CANCEL_SOURCE = SOURCE + "_CANCEL";
    /** Compensating-entry source types (leave_source_type is VARCHAR(40)). */
    public static final String IN_SERVICE_ENCASHMENT_REVERSAL_SOURCE = "IN_SERVICE_EL_ENCASHMENT_REVERSAL";
    public static final String TERMINAL_SETTLEMENT_REVERSAL_SOURCE = "TERMINAL_LEAVE_ENCASHMENT_REVERSAL";
    public static final String ENCASHMENT_REVERSED_EVENT_TYPE = CareerEventType.EARNED_LEAVE_ENCASHABLE.name() + "_REVERSED";

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd-MM-yyyy");

    private final EmployeeServiceBookRepository serviceBook;
    private final LeaveApplicationRepository applications;

    public LeaveServiceBookPostingService(EmployeeServiceBookRepository serviceBook, LeaveApplicationRepository applications) {
        this.serviceBook = serviceBook;
        this.applications = applications;
    }

    static String eventType(String leaveCode, boolean cancellation) {
        String base = switch (leaveCode) {
            case "EOL" -> "EOL_LWP";
            case "LND" -> "LEAVE_NOT_DUE";
            case "EDUCATIONAL" -> "EDUCATIONAL_LEAVE";
            case "SABBATICAL" -> "SABBATICAL_LEAVE";
            default -> leaveCode + "_LEAVE";
        };
        return cancellation ? base + "_CANCELLED" : base;
    }

    /** @return true when an entry was written by this call. */
    @Transactional
    public boolean post(LeaveApplication a, boolean cancellation, String actor) {
        return post(a, cancellation, actor, null);
    }

    /**
     * @param reason why a compensating entry is written (e.g. "converted to Earned Leave"); null for an ordinary cancellation or a sanction.
     * @return true when an entry was written by this call.
     */
    @Transactional
    public boolean post(LeaveApplication a, boolean cancellation, String actor, String reason) {
        applications.findForUpdate(a.getId());   // serialise deliveries of the same event; a no-op inside the leave workflow, which already holds this lock
        String type = eventType(a.getLeaveType().getCode(), cancellation);
        String source = cancellation ? CANCEL_SOURCE : SOURCE;   // the Service Book allows one entry per (source type, source id): the compensating entry is its own source
        if (serviceBook.existsByLeaveSourceTypeAndLeaveSourceIdAndEventType(source, a.getId(), type)) return false;
        String ref = "LV-" + a.getId();
        LocalDate today = LocalDate.now(LeavePolicyService.IST);
        EmployeeServiceBook entry = new EmployeeServiceBook(a.getEmployee(), cancellation ? today : a.getStartDate(), type);
        boolean increment = a.getPolicySnapshot() == null || !Boolean.FALSE.equals(a.getPolicySnapshot().get("countsForIncrement"));
        String days = a.getTotalDays().stripTrailingZeros().toPlainString();
        String period = "from " + DATE.format(a.getStartDate()) + " to " + DATE.format(a.getEndDate()) + " (" + days + (a.getTotalDays().compareTo(java.math.BigDecimal.ONE) == 0 ? " day)" : " days)");
        entry.setEventDescription(a.getLeaveType().getName() + " " + period + (cancellation ? " - CANCELLED" : "") + (increment ? "" : "; period does not count for increment"));
        StringBuilder narrative = new StringBuilder(a.getLeaveType().getName()).append(" sanctioned ").append(period);
        if (cancellation) narrative.append(" was ").append(reason != null && !reason.isBlank() ? reason.trim() : "cancelled").append(" on ").append(DATE.format(today));
        if (a.getConvertedFromApplicationId() != null) narrative.append(", by conversion of LV-").append(a.getConvertedFromApplicationId());
        if (!increment) narrative.append("; the period does not count for increment");
        narrative.append(". Leave application ").append(ref).append(actor == null ? "" : (cancellation ? "; processed by " : "; sanctioned by ") + actor).append('.');
        entry.setRemarks(narrative.toString());   // the e-Service Book page shows remarks in preference to the short description, so the readable narrative lives here
        entry.setOrderNumber(ref);
        entry.setOrderDate(today);
        entry.setMigrated(false);
        entry.linkLeaveSource(source, a.getId(), null, null, null);
        serviceBook.saveAndFlush(entry);
        return true;
    }

    /** Same as {@link #postEncashmentReversal(EmployeeServiceBook, String, String, Long, Long, String, String)}, resolving the original entry by id (a settlement stores only the id). */
    @Transactional
    public boolean postEncashmentReversal(Long originalEntryId, String label, String reversalSourceType, Long sourceId, Long reversalLedgerEntryId, String reason, String actor) {
        if (originalEntryId == null) return false;
        return serviceBook.findById(originalEntryId)
                .map(original -> postEncashmentReversal(original, label, reversalSourceType, sourceId, reversalLedgerEntryId, reason, actor))
                .orElse(false);
    }

    /**
     * Compensating entry for an approved encashment reversed before payment. The original entry is left untouched and stays visible; this entry records the reversal, its
     * reason and the actor, and links the reversal ledger entry and the original payable. Idempotent - a second call writes nothing.
     *
     * @param original            the original (sanction) Service Book entry being compensated
     * @param label               business name of the reversed event, e.g. "In-service Earned Leave encashment"
     * @param reversalSourceType  one of the *_REVERSAL_SOURCE constants
     * @param sourceId            the id of the reversed source (encashment application / terminal settlement)
     * @return true when an entry was written by this call.
     */
    @Transactional
    public boolean postEncashmentReversal(EmployeeServiceBook original, String label, String reversalSourceType, Long sourceId, Long reversalLedgerEntryId, String reason, String actor) {
        if (original == null || sourceId == null) return false;
        if (serviceBook.existsByLeaveSourceTypeAndLeaveSourceIdAndEventType(reversalSourceType, sourceId, ENCASHMENT_REVERSED_EVENT_TYPE)) return false;
        LocalDate today = LocalDate.now(LeavePolicyService.IST);
        EmployeeServiceBook entry = new EmployeeServiceBook(original.getEmployee(), today, ENCASHMENT_REVERSED_EVENT_TYPE);
        entry.setOrderNumber(original.getOrderNumber());
        entry.setOrderDate(today);
        entry.setEventDescription("Reversal of " + label + " " + original.getOrderNumber());
        entry.setRemarks(label + " " + original.getOrderNumber() + " recorded on " + DATE.format(original.getEventDate()) + " was reversed on " + DATE.format(today)
                + " before payment; the leave debited for it is restored to the Leave account. Reason: " + (reason == null || reason.isBlank() ? "not stated" : reason.trim())
                + (actor == null ? "" : ". Reversed by " + actor) + ". The original entry is retained.");
        entry.setMigrated(false);
        entry.linkLeaveSource(reversalSourceType, sourceId, reversalLedgerEntryId, original.getLeaveFinancialEventId(), null);
        serviceBook.saveAndFlush(entry);
        return true;
    }
}
