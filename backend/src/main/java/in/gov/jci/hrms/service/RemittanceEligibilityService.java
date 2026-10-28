package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.*;
import in.gov.jci.hrms.security.ScopedAccess;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Payments &amp; Remittance Workspace's "Ready for Payment" aggregation - read-only, across the four
 * source adapters (plan §2), excluding anything already live-allocated. Office/region/HO/ALL_JCI
 * scope is applied here per-item (not at a batch level - PayrollBatch itself carries no office, see
 * the plan's corrected architecture), the same {@link ScopedAccess} idiom used elsewhere
 * (PayrollRegionalSummaryReportService, ClaimAuthorization.scope()).
 */
@Service
@Transactional(readOnly = true)
public class RemittanceEligibilityService {

    public record ReadyItem(String sourceType, Long sourceId, Long employeeId, String employeeCode,
                             String employeeName, Long officeId, BigDecimal amount, String statusName) {}

    private final PayrollBatchRepository payrollBatches;
    private final PayrollMonthlyRecordRepository payrollMonthlyRecords;
    private final ClaimSupplementaryBillRepository claimSupplementaryBills;
    private final SupplementaryDisbursementRepository supplementaryDisbursements;
    private final TerminalSettlementBeneficiaryRepository terminalSettlementBeneficiaries;
    private final RemittanceAllocationRepository allocations;

    public RemittanceEligibilityService(PayrollBatchRepository payrollBatches, PayrollMonthlyRecordRepository payrollMonthlyRecords,
                                         ClaimSupplementaryBillRepository claimSupplementaryBills,
                                         SupplementaryDisbursementRepository supplementaryDisbursements,
                                         TerminalSettlementBeneficiaryRepository terminalSettlementBeneficiaries,
                                         RemittanceAllocationRepository allocations) {
        this.payrollBatches = payrollBatches;
        this.payrollMonthlyRecords = payrollMonthlyRecords;
        this.claimSupplementaryBills = claimSupplementaryBills;
        this.supplementaryDisbursements = supplementaryDisbursements;
        this.terminalSettlementBeneficiaries = terminalSettlementBeneficiaries;
        this.allocations = allocations;
    }

    public List<ReadyItem> listReadyForPayment(ScopedAccess access) {
        if (access instanceof ScopedAccess.None) {
            return List.of();
        }
        List<ReadyItem> result = new ArrayList<>();
        Set<Long> allocatedPayroll = Set.copyOf(allocations.findReservedSourceIds(RemittanceItem.PAYROLL_NET));
        for (PayrollBatch batch : payrollBatches.findByStatus(PayrollBatchStatus.FINANCE_APPROVED)) {
            for (PayrollMonthlyRecord r : payrollMonthlyRecords.findByBatch_Id(batch.getId())) {
                if (r.getNetAmount().signum() <= 0 || r.isSalaryHeld() || allocatedPayroll.contains(r.getTranId())) {
                    continue;
                }
                addIfInScope(result, access, RemittanceItem.PAYROLL_NET, r.getTranId(), r.getEmployee(), r.getNetAmount(), batch.getStatus().name());
            }
        }
        Set<Long> allocatedBills = Set.copyOf(allocations.findReservedSourceIds(RemittanceItem.CLAIM_SUPPLEMENTARY_BILL));
        for (ClaimSupplementaryBill b : claimSupplementaryBills.findByStatusInOrderByIdDesc(List.of(ClaimSupplementaryBill.Status.PENDING_AUTHORIZATION))) {
            if (!b.isPayeeVerified() || allocatedBills.contains(b.getId())) {
                continue;
            }
            addIfInScope(result, access, RemittanceItem.CLAIM_SUPPLEMENTARY_BILL, b.getId(), b.getEmployee(), b.getAmount(), b.getStatus().name());
        }
        Set<Long> allocatedDisbursements = Set.copyOf(allocations.findReservedSourceIds(RemittanceItem.LEAVE_SUPPLEMENTARY_DISBURSEMENT));
        for (SupplementaryDisbursement d : supplementaryDisbursements.findByStatusInOrderByIdDesc(List.of(SupplementaryDisbursement.Status.PENDING_AUTHORIZATION))) {
            if (!d.isPayeeVerified() || allocatedDisbursements.contains(d.getId())) {
                continue;
            }
            addIfInScope(result, access, RemittanceItem.LEAVE_SUPPLEMENTARY_DISBURSEMENT, d.getId(), d.getEmployee(), d.getAmount(), d.getStatus().name());
        }
        Set<Long> allocatedBeneficiaries = Set.copyOf(allocations.findReservedSourceIds(RemittanceItem.TERMINAL_SETTLEMENT_BENEFICIARY));
        for (TerminalSettlementBeneficiary ben : terminalSettlementBeneficiaries.findBySettlement_StatusAndPaymentStatus(TerminalSettlementStatus.APPROVED, "PENDING")) {
            if (allocatedBeneficiaries.contains(ben.getId())
                    || ben.getBankAccountNo() == null || ben.getBankAccountNo().isBlank()
                    || ben.getBankIfsc() == null || ben.getBankIfsc().isBlank()) {
                continue;
            }
            addIfInScope(result, access, RemittanceItem.TERMINAL_SETTLEMENT_BENEFICIARY, ben.getId(), ben.getSettlement().getEmployee(), ben.getAllocatedAmount(), ben.getPaymentStatus());
        }
        return result;
    }

    private void addIfInScope(List<ReadyItem> result, ScopedAccess access, String sourceType, Long sourceId, Employee employee, BigDecimal amount, String statusName) {
        Long officeId = employee.getRegionalOffice() != null ? employee.getRegionalOffice().getId() : null;
        if (access instanceof ScopedAccess.Offices scoped && (officeId == null || !scoped.officeIds().contains(officeId))) {
            return;
        }
        result.add(new ReadyItem(sourceType, sourceId, employee.getId(), employee.getEmployeeCode(), employee.getFullName(), officeId, amount, statusName));
    }
}
