package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.PayrollDashboardAmountsResponse;
import in.gov.jci.hrms.dto.PayrollDashboardResponse;
import in.gov.jci.hrms.entity.PayrollBatch;
import in.gov.jci.hrms.entity.PayrollBatchStatus;
import in.gov.jci.hrms.entity.PayrollMonthlyHeadItem;
import in.gov.jci.hrms.entity.PayrollMonthlyRecord;
import in.gov.jci.hrms.entity.PayrollMonthlyStatutoryItem;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.repository.PayrollBatchRepository;
import in.gov.jci.hrms.repository.PayrollMonthlyHeadItemRepository;
import in.gov.jci.hrms.repository.PayrollMonthlyRecordRepository;
import in.gov.jci.hrms.repository.PayrollMonthlyStatutoryItemRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

/**
 * Provides the Payroll Workspace's management view from immutable monthly payroll records.  It
 * intentionally reads paid figures rather than recreating them from current employee masters:
 * historical dashboards must remain faithful after a transfer, rate revision, or designation change.
 */
@Service
@Transactional(readOnly = true)
public class PayrollDashboardService {
    private static final int BASIC = 1, CDA = 7, IDA = 8, ARREAR_DA = 14, HRA = 9, TRANSPORT = 10,
            PROCUREMENT = 16, REMOTE_AREA = 21, ENCASHMENT = 20, CEA = 22, TDS = 40, GIS = 45, PTAX = 49;
    private static final int JCPF = 3, ARREAR_JCPF = 12, PENSION = 4, EMPLOYER_NPS = 15;

    private final PayrollBatchRepository batches;
    private final PayrollMonthlyRecordRepository records;
    private final PayrollMonthlyHeadItemRepository heads;
    private final PayrollMonthlyStatutoryItemRepository statutory;

    public PayrollDashboardService(PayrollBatchRepository batches, PayrollMonthlyRecordRepository records,
                                   PayrollMonthlyHeadItemRepository heads, PayrollMonthlyStatutoryItemRepository statutory) {
        this.batches = batches;
        this.records = records;
        this.heads = heads;
        this.statutory = statutory;
    }

    public PayrollDashboardResponse summary(int cycleYear, int cycleMonth, Long regionalOfficeId, Long batchId) {
        PayrollBatch selected = batchId == null
                ? batches.findBySalMonthAndSalYear(cycleMonth, cycleYear).orElse(null)
                : batches.findById(batchId).orElseThrow(() -> new MasterDataNotFoundException("Payroll Batch", batchId));
        String financialYear = selected == null ? financialYear(cycleYear, cycleMonth) : selected.getFinancialYear();
        List<PayrollMonthlyRecord> currentRecords = selected == null ? List.of() : scopedRecords(selected, regionalOfficeId);
        Amounts current = sum(currentRecords);

        Amounts ytd = new Amounts();
        for (PayrollBatch batch : batches.findAll()) {
            // A historical dashboard must stop at the selected salary month.  Including later
            // disbursements in the same FY would make (for example) a June dashboard show July+ figures.
            if (batch.getStatus() != PayrollBatchStatus.DISBURSED || !financialYear.equals(batch.getFinancialYear())
                    || period(batch.getSalYear(), batch.getSalMonth()) > period(cycleYear, cycleMonth)) continue;
            ytd.add(sum(scopedRecords(batch, regionalOfficeId)));
        }

        return new PayrollDashboardResponse(cycleYear, cycleMonth, financialYear, regionalOfficeId,
                selected == null ? null : selected.getId(), selected == null ? null : selected.getStatus().name(),
                currentRecords.size(), ytd.netPayment, current.response(), ytd.response());
    }

    private List<PayrollMonthlyRecord> scopedRecords(PayrollBatch batch, Long regionalOfficeId) {
        return records.findByBatch_Id(batch.getId()).stream()
                .filter(record -> regionalOfficeId == null || (record.getEmployee().getRegionalOffice() != null
                        && regionalOfficeId.equals(record.getEmployee().getRegionalOffice().getId())))
                .toList();
    }

    private Amounts sum(List<PayrollMonthlyRecord> payrollRecords) {
        Amounts amounts = new Amounts();
        for (PayrollMonthlyRecord record : payrollRecords) {
            amounts.salary = amounts.salary.add(head(record, BASIC).add(head(record, CDA)).add(head(record, IDA)).add(head(record, ARREAR_DA)));
            amounts.allowances = amounts.allowances.add(head(record, HRA).add(head(record, TRANSPORT)).add(head(record, PROCUREMENT)).add(head(record, REMOTE_AREA)));
            amounts.cea = amounts.cea.add(head(record, CEA));
            amounts.encashment = amounts.encashment.add(head(record, ENCASHMENT));
            amounts.gross = amounts.gross.add(zero(record.getGrossAmount()));
            amounts.tds = amounts.tds.add(head(record, TDS));
            amounts.professionalTax = amounts.professionalTax.add(head(record, PTAX));
            amounts.groupInsurance = amounts.groupInsurance.add(head(record, GIS));
            amounts.totalDeductions = amounts.totalDeductions.add(zero(record.getTotalDeductions()));
            amounts.netPayment = amounts.netPayment.add(zero(record.getNetAmount()));
            amounts.employerCpf = amounts.employerCpf.add(stat(record, JCPF)).add(stat(record, ARREAR_JCPF));
            amounts.pension = amounts.pension.add(stat(record, PENSION));
            amounts.employerNps = amounts.employerNps.add(stat(record, EMPLOYER_NPS));
        }
        return amounts;
    }

    private BigDecimal head(PayrollMonthlyRecord record, int headCount) {
        return heads.findByRecord_TranId(record.getTranId()).stream().filter(item -> item.getHeadCount() == headCount)
                .map(PayrollMonthlyHeadItem::getAmount).findFirst().orElse(BigDecimal.ZERO);
    }

    private BigDecimal stat(PayrollMonthlyRecord record, int headCount) {
        return statutory.findByRecord_TranId(record.getTranId()).stream().filter(item -> item.getStatHeadCount() == headCount)
                .map(PayrollMonthlyStatutoryItem::getAmount).findFirst().orElse(BigDecimal.ZERO);
    }

    private BigDecimal zero(BigDecimal value) { return value == null ? BigDecimal.ZERO : value; }

    private String financialYear(int year, int month) { return month >= 4 ? year + "-" + (year + 1) : (year - 1) + "-" + year; }
    private int period(int year, int month) { return year * 100 + month; }

    private static final class Amounts {
        private BigDecimal salary = BigDecimal.ZERO, allowances = BigDecimal.ZERO, cea = BigDecimal.ZERO, encashment = BigDecimal.ZERO,
                gross = BigDecimal.ZERO, tds = BigDecimal.ZERO, professionalTax = BigDecimal.ZERO, groupInsurance = BigDecimal.ZERO,
                totalDeductions = BigDecimal.ZERO, netPayment = BigDecimal.ZERO, employerCpf = BigDecimal.ZERO, pension = BigDecimal.ZERO,
                employerNps = BigDecimal.ZERO;
        private void add(Amounts other) {
            salary = salary.add(other.salary); allowances = allowances.add(other.allowances); cea = cea.add(other.cea); encashment = encashment.add(other.encashment);
            gross = gross.add(other.gross); tds = tds.add(other.tds); professionalTax = professionalTax.add(other.professionalTax); groupInsurance = groupInsurance.add(other.groupInsurance);
            totalDeductions = totalDeductions.add(other.totalDeductions); netPayment = netPayment.add(other.netPayment);
            employerCpf = employerCpf.add(other.employerCpf); pension = pension.add(other.pension); employerNps = employerNps.add(other.employerNps);
        }
        private PayrollDashboardAmountsResponse response() { return new PayrollDashboardAmountsResponse(salary, allowances, cea, encashment, gross, tds, professionalTax, groupInsurance, totalDeductions, netPayment, employerCpf, pension, employerNps); }
    }
}
