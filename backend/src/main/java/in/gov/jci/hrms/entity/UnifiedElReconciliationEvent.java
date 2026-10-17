package in.gov.jci.hrms.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Immutable audit link for one approved EL baseline reconciliation. */
@Entity
@Table(name = "unified_el_reconciliation_event")
public class UnifiedElReconciliationEvent {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(name = "baseline_id", nullable = false, unique = true) private UUID baselineId;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "employee_id", nullable = false) private Employee employee;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "leave_type_id", nullable = false) private LeaveType leaveType;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "entitlement_balance_id", nullable = false) private LeaveEntitlementBalance entitlementBalance;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "prior_ledger_entry_id") private LeaveLedgerEntry priorLedgerEntry;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "reconciliation_ledger_entry_id", nullable = false) private LeaveLedgerEntry reconciliationLedgerEntry;
    @Column(name = "verified_total_opening", nullable = false) private BigDecimal verifiedTotalOpening;
    @Column(name = "main_el_credit", nullable = false) private BigDecimal mainElCredit;
    @Column(name = "separate_el_credit", nullable = false) private BigDecimal separateElCredit;
    @Column(name = "applied_at", nullable = false) private Instant appliedAt = Instant.now();
    protected UnifiedElReconciliationEvent() {}
    public UnifiedElReconciliationEvent(UUID baselineId, Employee employee, LeaveType leaveType, LeaveEntitlementBalance balance, LeaveLedgerEntry prior, LeaveLedgerEntry ledger, BigDecimal total, BigDecimal main, BigDecimal separate) {
        this.baselineId=baselineId; this.employee=employee; this.leaveType=leaveType; this.entitlementBalance=balance; this.priorLedgerEntry=prior; this.reconciliationLedgerEntry=ledger; this.verifiedTotalOpening=total; this.mainElCredit=main; this.separateElCredit=separate;
    }
}
