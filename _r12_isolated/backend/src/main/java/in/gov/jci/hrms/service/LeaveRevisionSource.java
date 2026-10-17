package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.SupplementaryDisbursement;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * A financial source (an approved leave encashment) that can accrue retrospective pay revisions. The generic
 * LeaveFinancialRevisionService owns the arrear model; each source only supplies its frozen inputs and its
 * source-specific identifiers. A source must never expose or post leave ledger effects.
 */
public interface LeaveRevisionSource {
    /** Value stored in leave_financial_revisions.source_type. */
    String sourceType();
    /** leave_financial_events.event_kind for this source's arrear payable. */
    String arrearEventKind();
    /** leave_financial_events.source_type for the arrear payable (source_id = revision id). */
    String arrearEventSourceType();
    /** Payroll salary head code the arrear is posted under. */
    String payrollHeadCode();
    /** Service Book event type for the supplementary arrear entry. */
    String serviceBookEventType();
    /** Human sanction reference of the original transaction, e.g. ELE-12. */
    String sourceReference(Long sourceId);
    /** Lock the source row and return its frozen snapshot; controlled BusinessRuleViolationException if not approved / not resolvable. */
    Snapshot lockAndSnapshot(Long sourceId);
    /** True when every arrear of this source is paid by supplementary disbursement irrespective of the payee current status (terminal settlements). */
    default boolean alwaysSupplementary() { return false; }
    /** SupplementaryDisbursement source type used when this source is routed to the supplementary route. */
    default String supplementarySourceType() { return SupplementaryDisbursement.IN_SERVICE_ARREAR; }
    /** Entitlement formula of the ORIGINAL calculation (so an unchanged pay never yields a rounding-only arrear). Default: (Basic + DA) / 30 x (EL + HPL / 2). */
    default java.math.BigDecimal entitlement(java.math.BigDecimal basic, java.math.BigDecimal daRate, java.math.BigDecimal elDays, java.math.BigDecimal hplDays) {
        return LeaveFinancialRevisionService.entitlement(basic, daRate, elDays, hplDays);
    }

    record Snapshot(Employee payee, LocalDate originalEffectiveDate, BigDecimal elDays, BigDecimal hplDays,
                    BigDecimal basic, BigDecimal daRate, BigDecimal originalEntitlement, String formulaVersion) {}
}
