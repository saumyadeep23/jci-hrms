package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Generic retrospective-pay (arrear) engine for approved leave encashments (in-service EL, terminal EL/HPL).
 *
 * <p>Invariants: (1) a revision is a FINANCIAL event - this class has no dependency on the statutory leave ledger or
 * leave balances and never posts a leave debit; (2) the original frozen days and pay snapshot are only read, never
 * rewritten; (3) the cumulative model (revised total - original - prior live arrears) prevents double payment across
 * successive revisions; (4) identity (source, arrear type, revision ref) is unique in the database and the source row is
 * locked first, so duplicate/concurrent generation converges on one revision; (5) eligibility is derived from the
 * historical source only - the payee's current employment status is NOT a precondition (retired payees are supported);
 * (6) calculation never authorises payment: CALCULATED -> VERIFIED -> APPROVED(DISBURSEMENT_PENDING) -> DISBURSED with
 * maker != verifier != approver.
 */
@Service
@Transactional(readOnly = true)
public class LeaveFinancialRevisionService {
    public static final String FORMULA_VERSION = "CPSE_BASIC_DA_30_V1";
    private static final BigDecimal HUNDRED = new BigDecimal("100"), DIVISOR = new BigDecimal("30"), HALF = new BigDecimal("0.5");
    private static final Set<String> ARREAR_TYPES = Set.of("DA_REVISION", "PAY_REVISION", "CORRECTION");
    private static final Set<EmployeeStatus> IN_SERVICE_PAYEE = EnumSet.of(EmployeeStatus.ACTIVE, EmployeeStatus.ON_PROBATION, EmployeeStatus.ON_LEAVE, EmployeeStatus.SUSPENDED);

    private final LeaveFinancialRevisionRepository revisions;
    private final LeaveFinancialEventRepository events;
    private final EmployeeRepository employees;
    private final RegularPayFixationRepository fixations;
    private final DaRateHistoryRepository daRates;
    private final EmployeeServiceBookRepository serviceBook;
    private final Map<String, LeaveRevisionSource> sources;
    private SupplementaryDisbursementService supplementary;
    @org.springframework.beans.factory.annotation.Autowired(required = false) void setSupplementary(@org.springframework.context.annotation.Lazy SupplementaryDisbursementService value) { this.supplementary = value; }

    public LeaveFinancialRevisionService(LeaveFinancialRevisionRepository revisions, LeaveFinancialEventRepository events, EmployeeRepository employees,
                                         RegularPayFixationRepository fixations, DaRateHistoryRepository daRates, EmployeeServiceBookRepository serviceBook,
                                         List<LeaveRevisionSource> sources) {
        this.revisions = revisions; this.events = events; this.employees = employees; this.fixations = fixations;
        this.daRates = daRates; this.serviceBook = serviceBook;
        this.sources = sources.stream().collect(Collectors.toMap(LeaveRevisionSource::sourceType, s -> s));
    }

    /** (Basic + DA) / 30 x (EL days + HPL days / 2), rounded once to 2dp - identical to the original encashment formula when HPL is zero. */
    public static BigDecimal entitlement(BigDecimal basic, BigDecimal daRate, BigDecimal elDays, BigDecimal hplDays) {
        BigDecimal monthly = basic.add(basic.multiply(daRate).divide(HUNDRED, 10, RoundingMode.HALF_UP));
        BigDecimal daily = monthly.divide(DIVISOR, 10, RoundingMode.HALF_UP);
        return daily.multiply(elDays.add(hplDays.multiply(HALF))).setScale(2, RoundingMode.HALF_UP);
    }

    @Transactional
    public LeaveFinancialRevision calculate(String sourceType, Long sourceId, String arrearType, String revisionRef,
                                            LocalDate revisionEffectiveDate, Long makerEmployeeId, String remarks) {
        requireActor(makerEmployeeId);
        LeaveRevisionSource source = source(sourceType);
        if (!ARREAR_TYPES.contains(arrearType)) throw rule("ARREAR_TYPE_INVALID");
        if (revisionRef == null || revisionRef.isBlank() || revisionEffectiveDate == null) throw rule("REVISION_REFERENCE_REQUIRED");
        LeaveRevisionSource.Snapshot s = source.lockAndSnapshot(sourceId); // pessimistic lock on the source serialises duplicate generation
        Optional<LeaveFinancialRevision> existing = revisions.findBySourceTypeAndSourceIdAndArrearTypeAndRevisionRef(sourceType, sourceId, arrearType, revisionRef);
        if (existing.isPresent()) return existing.get();
        if (revisionEffectiveDate.isAfter(s.originalEffectiveDate())) throw rule("REVISION_DOES_NOT_COVER_ORIGINAL_EFFECTIVE_DATE");

        RegularPayFixation fixation = fixations.findByEmployee_IdOrderByEffectiveFromAsc(s.payee().getId()).stream()
                .filter(f -> !f.getEffectiveFrom().isAfter(s.originalEffectiveDate()) && (f.getEffectiveTo() == null || !f.getEffectiveTo().isBefore(s.originalEffectiveDate())))
                .reduce((a, b) -> b).orElseThrow(() -> rule("PAY_REVISION_NOT_RESOLVED"));
        BigDecimal revisedDa = daRates.findTopByScaleTypeAndActiveTrueAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(
                fixation.getGradeScale().getScaleType(), s.originalEffectiveDate()).orElseThrow(() -> rule("PAY_REVISION_NOT_RESOLVED")).getDaPercentage();
        BigDecimal revisedBasic = fixation.getBasicPay();

        BigDecimal revisedTotal = source.entitlement(revisedBasic, revisedDa, s.elDays(), s.hplDays());
        BigDecimal prior = revisions.findBySourceTypeAndSourceIdOrderByIdAsc(sourceType, sourceId).stream()
                .filter(r -> r.getStatus() != LeaveFinancialRevisionStatus.REJECTED && r.getStatus() != LeaveFinancialRevisionStatus.REVERSED)
                .map(LeaveFinancialRevision::getArrearAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal arrear = revisedTotal.subtract(s.originalEntitlement()).subtract(prior);
        if (arrear.signum() <= 0) throw rule("NO_ARREAR_DUE");

        Employee maker = employee(makerEmployeeId);
        return revisions.saveAndFlush(new LeaveFinancialRevision(sourceType, sourceId, s.payee(), arrearType, revisionRef, revisionEffectiveDate,
                s.originalEffectiveDate(), s.elDays(), s.hplDays(), s.basic(), s.daRate(), revisedBasic, revisedDa, s.originalEntitlement(), prior,
                revisedTotal, arrear, FORMULA_VERSION, maker, remarks));
    }

    @Transactional
    public LeaveFinancialRevision verify(Long revisionId, Long verifierEmployeeId, boolean payeeDetailsVerified) {
        requireActor(verifierEmployeeId);
        LeaveFinancialRevision r = lock(revisionId);
        if (r.getStatus() != LeaveFinancialRevisionStatus.CALCULATED) throw rule("ARREAR_ALREADY_PROCESSED");
        if (verifierEmployeeId.equals(r.getCalculatedBy().getId())) throw rule("FINANCIAL_APPROVAL_CONFLICT");
        if (!IN_SERVICE_PAYEE.contains(r.getEmployee().getStatus()) && !payeeDetailsVerified) throw rule("PAYEE_PAYMENT_DETAILS_REQUIRE_VERIFICATION");
        r.verify(employee(verifierEmployeeId), payeeDetailsVerified);
        return r;
    }

    /** Idempotent: a retry after approval returns the existing revision/payable; it never creates a second event. */
    @Transactional
    public LeaveFinancialRevision approve(Long revisionId, Long approverEmployeeId) {
        requireActor(approverEmployeeId);
        LeaveFinancialRevision r = lock(revisionId);
        if (r.getStatus() == LeaveFinancialRevisionStatus.DISBURSEMENT_PENDING || r.getStatus() == LeaveFinancialRevisionStatus.DISBURSED) {
            if (r.getApprovedBy() != null && r.getApprovedBy().getId().equals(approverEmployeeId)) return r;
            throw rule("ARREAR_ALREADY_PROCESSED");
        }
        if (r.getStatus() != LeaveFinancialRevisionStatus.VERIFIED) throw rule("ARREAR_VERIFICATION_REQUIRED");
        if (approverEmployeeId.equals(r.getCalculatedBy().getId()) || approverEmployeeId.equals(r.getVerifiedBy().getId())) throw rule("FINANCIAL_APPROVAL_CONFLICT");
        LeaveRevisionSource src = source(r.getSourceType());
        Employee approver = employee(approverEmployeeId);
        LocalDate today = LocalDate.now();
        LeaveFinancialEvent event = events.findBySourceTypeAndSourceIdAndEventKindAndStatusNot(src.arrearEventSourceType(), r.getId(), src.arrearEventKind(), LeaveFinancialEventStatus.REVERSED)
                .orElseGet(() -> events.saveAndFlush(new LeaveFinancialEvent(r.getEmployee(), src.arrearEventSourceType(), r.getId(), src.arrearEventKind(), r.getArrearAmount(),
                        today, today.getYear(), today.getMonthValue(), "Retrospective " + r.getArrearType() + " arrear (" + r.getRevisionRef() + ") on " + src.sourceReference(r.getSourceId()), approver)));
        r.approve(approver, event);
        if (src.alwaysSupplementary() || !SupplementaryDisbursementService.isPayrollActive(r.getEmployee())) routeToSupplementary(r, src);
        return r;
    }

    @Transactional
    public LeaveFinancialRevision reject(Long revisionId, Long actorEmployeeId, String reason) {
        requireActor(actorEmployeeId);
        LeaveFinancialRevision r = lock(revisionId);
        if (r.getStatus() != LeaveFinancialRevisionStatus.CALCULATED && r.getStatus() != LeaveFinancialRevisionStatus.VERIFIED) throw rule("ARREAR_ALREADY_PROCESSED");
        r.reject(reason);
        return r;
    }

    // ---- Payroll integration (event identity distinguishes ORIGINAL from ARREAR; ingestion is once-only) ----

    private Set<String> arrearKinds() { return sources.values().stream().map(LeaveRevisionSource::arrearEventKind).collect(Collectors.toSet()); }

    /** Approved, not-yet-ingested arrear payables grouped by payee. Separated payees are included: eligibility never depends on ACTIVE status. */
    public Map<Long, List<LeaveFinancialEvent>> pendingArrearEventsByEmployee() {
        return events.findByEventKindInAndStatusAndPayrollRunIsNull(arrearKinds(), LeaveFinancialEventStatus.PENDING).stream()
                .collect(Collectors.groupingBy(e -> e.getEmployee().getId()));
    }

    public String payrollHeadCode(LeaveFinancialEvent e) {
        return sources.values().stream().filter(s -> s.arrearEventKind().equals(e.getEventKind())).findFirst().orElseThrow(() -> rule("ARREAR_SOURCE_UNKNOWN")).payrollHeadCode();
    }

    @Transactional public void ingest(LeaveFinancialEvent e, PayrollRun run) { if (e.getStatus() == LeaveFinancialEventStatus.PENDING && e.getPayrollRun() == null) e.ingestInto(run); }

    /** Payroll run finalised: arrear payables become DISBURSED and the supplementary Service Book entry is written exactly once per revision. */
    @Transactional
    public void onRunFinalized(PayrollRun run) {
        for (LeaveFinancialEvent e : events.findByPayrollRunIdAndEventKindIn(run.getId(), arrearKinds())) {
            if (e.getStatus() == LeaveFinancialEventStatus.DISBURSED) continue;
            e.markDisbursed();
            onEventDisbursed(e, String.format("payroll cycle %d-%02d", run.getCycleYear(), run.getCycleMonth()));
        }
    }

    /**
     * Shared completion for an arrear payable, whichever channel paid it (payroll finalisation or a supplementary disbursement): the revision becomes
     * DISBURSED and its supplementary Service Book entry is written exactly once. Returns the Service Book entry id (null when the event is not an arrear).
     */
    @Transactional
    public Long onEventDisbursed(LeaveFinancialEvent e, String channelNote) {
        return revisions.findByFinancialEventIdIn(List.of(e.getId())).stream().findFirst().map(r -> {
            if (r.getStatus() != LeaveFinancialRevisionStatus.DISBURSED) r.disbursed(writeArrearServiceBookEntry(r, channelNote).getId());
            return r.getServiceBookEntryId();
        }).orElse(null);
    }

    /**
     * Payroll compute: an approved in-service arrear whose payee is no longer payroll-active (retired/separated after approval) must not be paid through
     * salary payroll - it is handed to the supplementary disbursement route instead (idempotent).
     */
    @Transactional
    public void routePendingForNonActive(Map<Long, List<LeaveFinancialEvent>> pendingByEmployee, Set<Long> payrollActiveEmployeeIds) {
        for (var entry : pendingByEmployee.entrySet()) {
            if (payrollActiveEmployeeIds.contains(entry.getKey())) continue;
            for (LeaveFinancialEvent e : entry.getValue()) {
                revisions.findByFinancialEventIdIn(List.of(e.getId())).stream().findFirst().ifPresent(r -> routeToSupplementary(r, source(r.getSourceType())));
            }
        }
    }

    private void routeToSupplementary(LeaveFinancialRevision r, LeaveRevisionSource src) {
        if (supplementary == null) throw rule("SUPPLEMENTARY_ROUTE_UNAVAILABLE");
        supplementary.createFor(src.supplementarySourceType(), r.getId(), src.sourceReference(r.getSourceId()) + "/" + r.getRevisionRef(), r.getFinancialEvent(), r.getEmployee(),
                r.getArrearAmount(), r.getApprovedBy(), r.isPayeeDetailsVerified());
    }

    private EmployeeServiceBook writeArrearServiceBookEntry(LeaveFinancialRevision r, String channelNote) {
        LeaveRevisionSource src = source(r.getSourceType());
        LocalDate today = LocalDate.now();
        EmployeeServiceBook sb = new EmployeeServiceBook(r.getEmployee(), today, src.serviceBookEventType());
        sb.setOrderNumber(src.sourceReference(r.getSourceId()));
        sb.setOrderDate(today);
        sb.setGrossAmount(r.getArrearAmount());
        sb.setEventDescription("Leave Encashment - Retrospective Pay Arrear (" + r.getArrearType() + ")");
        sb.setRemarks(String.format("Financial arrear only - NO leave debit. Revision %s (%s, effective %s) against sanctioned %s: original entitlement Rs.%s, prior arrears Rs.%s, "
                        + "revised cumulative entitlement Rs.%s, incremental arrear Rs.%s on frozen EL %s / HPL %s days. Approved by employee %s; disbursed via %s.",
                r.getRevisionRef(), r.getArrearType(), r.getRevisionEffectiveDate(), src.sourceReference(r.getSourceId()), r.getOriginalEntitlement(), r.getPriorArrears(),
                r.getRevisedCumulativeEntitlement(), r.getArrearAmount(), r.getFrozenElDays(), r.getFrozenHplDays(), r.getApprovedBy().getId(), channelNote));
        sb.setMigrated(false);
        sb.linkLeaveSource(r.getSourceType(), r.getSourceId(), null, r.getFinancialEvent().getId(), r.getId());
        return serviceBook.saveAndFlush(sb);
    }

    // ---- Original encashment payable identity (tracking only; payroll still consumes the application row) ----

    @Transactional
    public LeaveFinancialEvent trackOriginalInService(LeaveEncashmentApplication app, Employee actor) {
        LocalDate today = LocalDate.now();
        return events.findBySourceTypeAndSourceIdAndEventKindAndStatusNot("EL_ENCASHMENT", app.getId(), "EL_ENCASHMENT_PAYABLE", LeaveFinancialEventStatus.REVERSED)
                .orElseGet(() -> events.saveAndFlush(new LeaveFinancialEvent(app.getEmployee(), "EL_ENCASHMENT", app.getId(), "EL_ENCASHMENT_PAYABLE", app.getGrossAmount(),
                        today, today.getYear(), today.getMonthValue(), "In-service EL encashment ELE-" + app.getId(), actor)));
    }

    @Transactional
    public void advanceOriginalInService(Long applicationId, PayrollRun run, boolean disbursed) {
        events.findBySourceTypeAndSourceIdAndEventKindAndStatusNot("EL_ENCASHMENT", applicationId, "EL_ENCASHMENT_PAYABLE", LeaveFinancialEventStatus.REVERSED).ifPresent(e -> {
            if (disbursed) { if (e.getStatus() != LeaveFinancialEventStatus.DISBURSED) e.markDisbursed(); }
            else ingest(e, run);
        });
    }

    private void requireActor(Long id) { if (id == null) throw rule("ACTOR_EMPLOYEE_REQUIRED"); }
    /** Post-approval correction of an in-service encashment: the original payable is marked REVERSED (the row is kept for audit). */
    @Transactional
    public void reverseOriginalInService(Long applicationId) {
        events.findBySourceTypeAndSourceIdAndEventKindAndStatusNot("EL_ENCASHMENT", applicationId, "EL_ENCASHMENT_PAYABLE", LeaveFinancialEventStatus.REVERSED).ifPresent(LeaveFinancialEvent::markReversed);
    }

    /** Finance work-list (read-only). */
    public List<LeaveFinancialRevision> list(Collection<LeaveFinancialRevisionStatus> statuses) {
        return revisions.findByStatusInOrderByIdDesc(statuses == null || statuses.isEmpty() ? EnumSet.allOf(LeaveFinancialRevisionStatus.class) : statuses);
    }

    private LeaveFinancialRevision lock(Long id) { return revisions.findForUpdate(id).orElseThrow(() -> rule("ARREAR_NOT_FOUND")); }
    private LeaveRevisionSource source(String type) { LeaveRevisionSource s = sources.get(type); if (s == null) throw rule("ARREAR_SOURCE_UNKNOWN"); return s; }
    private Employee employee(Long id) { return employees.findById(id).orElseThrow(() -> rule("EMPLOYEE_NOT_FOUND")); }
    private BusinessRuleViolationException rule(String code) { return new BusinessRuleViolationException(code); }
}
