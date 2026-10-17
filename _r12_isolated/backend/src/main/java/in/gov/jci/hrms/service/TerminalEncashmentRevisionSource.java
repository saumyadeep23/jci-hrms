package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.CareerEventType;
import in.gov.jci.hrms.entity.LeaveFinancialRevision;
import in.gov.jci.hrms.entity.TerminalSettlement;
import in.gov.jci.hrms.entity.TerminalSettlementStatus;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.TerminalSettlementRepository;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Arrear source for an APPROVED/DISBURSED terminal EL/HPL settlement: the ORIGINAL frozen EL/HPL days, basic and DA rate are read from the settlement row.
 * Eligibility never depends on the employee's current status (a separated employee is the normal case) and nothing here can touch the leave account.
 */
@Component
public class TerminalEncashmentRevisionSource implements LeaveRevisionSource {
    private static final BigDecimal THIRTY = new BigDecimal("30"), TWO = new BigDecimal("2");
    private final TerminalSettlementRepository settlements;
    private final PayrollComputationService payroll;

    public TerminalEncashmentRevisionSource(TerminalSettlementRepository settlements, PayrollComputationService payroll) { this.settlements = settlements; this.payroll = payroll; }

    @Override public String sourceType() { return LeaveFinancialRevision.TERMINAL; }
    @Override public String arrearEventKind() { return "TERMINAL_SETTLEMENT_ARREAR_PAYABLE"; }
    @Override public String arrearEventSourceType() { return "TERMINAL_LEAVE_ARREAR"; }
    @Override public String payrollHeadCode() { return "TERM_ENCASH_ARREAR"; }
    @Override public String serviceBookEventType() { return CareerEventType.EARNED_LEAVE_ENCASHABLE.name(); }
    @Override public String sourceReference(Long sourceId) { return "TSE-" + sourceId; }
    @Override public boolean alwaysSupplementary() { return true; }
    @Override public String supplementarySourceType() { return in.gov.jci.hrms.entity.SupplementaryDisbursement.TERMINAL_ARREAR; }

    /** Same operations as TerminalSettlementService.resolveLeaveEncashment(): EL at (Basic+DA)/30, HPL at half of it, each rounded to 2dp then summed. */
    @Override
    public BigDecimal entitlement(BigDecimal basic, BigDecimal daRate, BigDecimal elDays, BigDecimal hplDays) {
        BigDecimal da = payroll.computeDearnessAllowance(basic, daRate);
        BigDecimal elCash = basic.add(da).divide(THIRTY, 10, RoundingMode.HALF_UP).multiply(elDays).setScale(2, RoundingMode.HALF_UP);
        BigDecimal half = basic.divide(TWO, 10, RoundingMode.HALF_UP).add(da.divide(TWO, 10, RoundingMode.HALF_UP));
        BigDecimal hplCash = half.divide(THIRTY, 10, RoundingMode.HALF_UP).multiply(hplDays).setScale(2, RoundingMode.HALF_UP);
        return elCash.add(hplCash);
    }

    @Override
    public Snapshot lockAndSnapshot(Long id) {
        TerminalSettlement s = settlements.findForUpdate(id).orElseThrow(() -> new BusinessRuleViolationException("TERMINAL_SETTLEMENT_NOT_FOUND"));
        if (s.getStatus() != TerminalSettlementStatus.APPROVED && s.getStatus() != TerminalSettlementStatus.DISBURSED) throw new BusinessRuleViolationException("ARREAR_SOURCE_NOT_APPROVED");
        if (s.getLastBasicPay() == null || s.getDaRatePercentage() == null || s.getTotalLeaveEncashment() == null) throw new BusinessRuleViolationException("PAY_REVISION_NOT_RESOLVED");
        return new Snapshot(s.getEmployee(), s.getSeparationDate(), s.getElDaysEncashed(), s.getHplDaysEncashed(), s.getLastBasicPay(), s.getDaRatePercentage(),
                s.getTotalLeaveEncashment(), LeaveFinancialRevisionService.FORMULA_VERSION);
    }
}
