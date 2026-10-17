package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.ApprovalStatus;
import in.gov.jci.hrms.entity.EncashmentType;
import in.gov.jci.hrms.entity.LeaveEncashmentApplication;
import in.gov.jci.hrms.entity.LeaveFinancialRevision;
import in.gov.jci.hrms.entity.CareerEventType;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.LeaveEncashmentApplicationRepository;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

/** Arrear source for an approved IN_SERVICE_EL encashment: frozen days + frozen pay snapshot from the application row. */
@Component
public class InServiceEncashmentRevisionSource implements LeaveRevisionSource {
    private final LeaveEncashmentApplicationRepository applications;

    public InServiceEncashmentRevisionSource(LeaveEncashmentApplicationRepository applications) { this.applications = applications; }

    @Override public String sourceType() { return LeaveFinancialRevision.IN_SERVICE_EL; }
    @Override public String arrearEventKind() { return "EL_ENCASHMENT_ARREAR_PAYABLE"; }
    @Override public String arrearEventSourceType() { return "EL_ENCASHMENT_ARREAR"; }
    @Override public String payrollHeadCode() { return "EL_ENCASHMENT_ARREAR"; }
    @Override public String serviceBookEventType() { return CareerEventType.EARNED_LEAVE_ENCASHABLE.name(); }
    @Override public String sourceReference(Long sourceId) { return "ELE-" + sourceId; }

    @Override
    public Snapshot lockAndSnapshot(Long id) {
        LeaveEncashmentApplication a = applications.findForUpdate(id)
                .orElseThrow(() -> new BusinessRuleViolationException("ENCASHMENT_NOT_FOUND"));
        if (a.getEncashmentType() != EncashmentType.IN_SERVICE_EL) throw new BusinessRuleViolationException("IN_SERVICE_EL_ENCASHMENT_REQUIRED");
        if (a.getFinanceApprovalStatus() != ApprovalStatus.APPROVED) throw new BusinessRuleViolationException("ARREAR_SOURCE_NOT_APPROVED");
        if (a.getBasicPayApplied() == null || a.getDaRateApplied() == null || a.getGrossAmount() == null || a.getCalcEffectiveDate() == null)
            throw new BusinessRuleViolationException("PAY_REVISION_NOT_RESOLVED: original encashment has no frozen pay snapshot");
        return new Snapshot(a.getEmployee(), a.getCalcEffectiveDate(), a.getElDaysClaimed(), BigDecimal.ZERO,
                a.getBasicPayApplied(), a.getDaRateApplied(), a.getGrossAmount(), a.getCalcFormulaVersion());
    }
}
