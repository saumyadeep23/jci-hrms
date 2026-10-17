package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.UnifiedElReconciliationPreview;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.util.UUID;

/** Reclassifies an approved EL baseline into the 300-day main account and separate credit without replaying later movements. */
@Service
public class UnifiedElReconciliationService {
    private static final BigDecimal CAP = BigDecimal.valueOf(300), MAX = BigDecimal.valueOf(315), ZERO = BigDecimal.ZERO;
    private final LeaveBaselineInitializationRepository baselines; private final LeaveEntitlementBalanceRepository balances;
    private final LeaveLedgerEntryRepository ledger; private final UnifiedElReconciliationEventRepository events;
    public UnifiedElReconciliationService(LeaveBaselineInitializationRepository baselines, LeaveEntitlementBalanceRepository balances, LeaveLedgerEntryRepository ledger, UnifiedElReconciliationEventRepository events) { this.baselines=baselines; this.balances=balances; this.ledger=ledger; this.events=events; }
    @Transactional(readOnly = true) public UnifiedElReconciliationPreview preview(UUID id) { return project(load(id)); }
    @Transactional public UnifiedElReconciliationPreview apply(UUID id) {
        LeaveBaselineInitialization baseline=load(id);
        if (!"EL".equals(baseline.getLeaveType().getCode())) throw new BusinessRuleViolationException("Separate EL Credit reconciliation applies only to EL.");
        if (events.existsByBaselineId(id)) return project(baseline);
        UnifiedElReconciliationPreview p=project(baseline);
        LeaveEntitlementBalance b=balances.findByEmployeeIdAndLeaveTypeIdAndYear(baseline.getEmployee().getId(), baseline.getLeaveType().getId(), baseline.getAsOnDate().getYear()).orElseGet(() -> new LeaveEntitlementBalance(baseline.getEmployee(), baseline.getLeaveType(), baseline.getAsOnDate().getYear()));
        BigDecimal oldOpening=n(b.getOpeningBalance()), oldSeparate=n(b.getSeparateAccountOpening());
        BigDecimal mainDelta=p.mainElCredit().subtract(oldOpening), separateDelta=p.separateElCredit().subtract(oldSeparate);
        b.setOpeningBalance(p.mainElCredit()); b.setSeparateAccountOpening(p.separateElCredit());
        b.setCurrentBalance(n(b.getCurrentBalance()).add(mainDelta)); b.setAvailableBalance(n(b.getAvailableBalance()).add(mainDelta));
        b.setEncashableOpening(p.mainElCredit()); b.setEncashableCurrent(n(b.getEncashableCurrent()).add(mainDelta)); b.setEncashableAvailable(n(b.getEncashableAvailable()).add(mainDelta));
        b.setSeparateAccountCurrent(n(b.getSeparateAccountCurrent()).add(separateDelta)); b.setSeparateAccountAvailable(n(b.getSeparateAccountAvailable()).add(separateDelta));
        b=balances.saveAndFlush(b);
        LeaveLedgerEntry prior=ledger.findByEmployeeIdAndSourceAndEntryDateBetween(baseline.getEmployee().getId(), LeaveLedgerSource.BASELINE_TAKEON, baseline.getAsOnDate(), baseline.getAsOnDate()).stream().findFirst().orElse(null);
        LeaveLedgerEntry entry=new LeaveLedgerEntry(baseline.getEmployee(), baseline.getLeaveType(), baseline.getAsOnDate(), ZERO, "Unified EL reconciliation: main " + p.mainElCredit() + ", separate " + p.separateElCredit(), LeaveLedgerSource.UNIFIED_EL_RECONCILIATION);
        entry.setCorrectionOf(prior); entry=ledger.saveAndFlush(entry);
        events.saveAndFlush(new UnifiedElReconciliationEvent(id, baseline.getEmployee(), baseline.getLeaveType(), b, prior, entry, p.verifiedTotalOpeningEl(), p.mainElCredit(), p.separateElCredit()));
        return project(baseline);
    }
    private UnifiedElReconciliationPreview project(LeaveBaselineInitialization x) {
        if (!"EL".equals(x.getLeaveType().getCode())) throw new BusinessRuleViolationException("Separate EL Credit reconciliation applies only to EL.");
        BigDecimal total=n(x.getOpeningBalance()); if(total.compareTo(MAX)>0) throw new BusinessRuleViolationException("Verified EL opening balance above 315 days is not permitted: maximum is 300 main EL days plus 15 Separate EL Credit days.");
        BigDecimal main=total.min(CAP), separate=total.subtract(main);
        LeaveEntitlementBalance b=balances.findByEmployeeIdAndLeaveTypeIdAndYear(x.getEmployee().getId(), x.getLeaveType().getId(), x.getAsOnDate().getYear()).orElse(null);
        BigDecimal old=n(b==null?ZERO:b.getOpeningBalance()), oldSeparate=n(b==null?ZERO:b.getSeparateAccountOpening());
        BigDecimal current=n(b==null?ZERO:b.getCurrentBalance()).add(main.subtract(old));
        BigDecimal available=n(b==null?ZERO:b.getAvailableBalance()).add(main.subtract(old));
        BigDecimal separateCurrent=n(b==null?ZERO:b.getSeparateAccountCurrent()).add(separate.subtract(oldSeparate));
        return new UnifiedElReconciliationPreview(x.getBaselineId(), x.getEmployee().getId(), x.getEmployee().getEmployeeCode(), total, main, separate,
            b==null?ZERO:n(b.getAvailedDays()), b==null?ZERO:n(b.getReservedDays()), b==null?ZERO:n(b.getEncashedDays()), current, available, separateCurrent, events.existsByBaselineId(x.getBaselineId()));
    }
    private LeaveBaselineInitialization load(UUID id) { return baselines.findById(id).orElseThrow(() -> new MasterDataNotFoundException("Leave baseline", id)); }
    private BigDecimal n(BigDecimal value) { return value==null?ZERO:value; }
}
