package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.PayrollBatch;
import in.gov.jci.hrms.entity.PayrollMonthlyHeadItem;
import in.gov.jci.hrms.entity.PayrollMonthlyRecord;
import in.gov.jci.hrms.entity.PayrollMonthlyStatutoryItem;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.repository.PayrollBatchRepository;
import in.gov.jci.hrms.repository.PayrollMonthlyHeadItemRepository;
import in.gov.jci.hrms.repository.PayrollMonthlyRecordRepository;
import in.gov.jci.hrms.repository.PayrollMonthlyStatutoryItemRepository;
import in.gov.jci.hrms.repository.EmployeeNpsDeclarationRepository;
import net.sf.jasperreports.engine.JasperCompileManager;
import net.sf.jasperreports.engine.JasperExportManager;
import net.sf.jasperreports.engine.JasperFillManager;
import net.sf.jasperreports.engine.JasperPrint;
import net.sf.jasperreports.engine.JasperReport;
import net.sf.jasperreports.engine.data.JRMapCollectionDataSource;
import net.sf.jasperreports.engine.export.ooxml.JRXlsxExporter;
import net.sf.jasperreports.export.SimpleExporterInput;
import net.sf.jasperreports.export.SimpleOutputStreamExporterOutput;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.time.Month;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Renders the six supplied statutory-schedule layouts using immutable HRMS payroll rows.
 * The JRXML designs, groups and totals are retained; only their retired Oracle SQL query is blank.
 */
@Service
@Transactional(readOnly = true)
public class PayrollScheduleJasperReportService {
    private static final int BASIC = 1, DA_CDA = 7, DA_IDA = 8, ARREAR_DA = 14;
    private static final int CPF = 27, VPF = 28, CPF_LOAN_PRINCIPAL = 30, CPF_LOAN_INTEREST = 31;
    private static final int INCOME_TAX = 40, RECREATION_CLUB = 42, GROUP_INSURANCE = 45, COOPERATIVE = 46, PTAX = 49, NPS = 62;
    private static final int JCPF = 3, ARREAR_JCPF = 12, PENSION = 4, JNPS = 15;

    private final PayrollBatchRepository batches;
    private final PayrollMonthlyRecordRepository records;
    private final PayrollMonthlyHeadItemRepository heads;
    private final PayrollMonthlyStatutoryItemRepository statutory;
    private final EmployeeNpsDeclarationRepository npsDeclarations;

    public PayrollScheduleJasperReportService(PayrollBatchRepository batches, PayrollMonthlyRecordRepository records,
                                              PayrollMonthlyHeadItemRepository heads, PayrollMonthlyStatutoryItemRepository statutory,
                                              EmployeeNpsDeclarationRepository npsDeclarations) {
        this.batches = batches; this.records = records; this.heads = heads; this.statutory = statutory; this.npsDeclarations = npsDeclarations;
    }

    public byte[] pdf(Long batchId, PayrollReportService.ReportType type, String downloadedBy) { return export(batchId, type, downloadedBy, false); }
    public byte[] xlsx(Long batchId, PayrollReportService.ReportType type, String downloadedBy) { return export(batchId, type, downloadedBy, true); }

    private byte[] export(Long batchId, PayrollReportService.ReportType type, String downloadedBy, boolean excel) {
        String template = template(type);
        PayrollBatch batch = batches.findById(batchId).orElseThrow(() -> new MasterDataNotFoundException("Payroll Batch", batchId));
        try {
            JasperReport report = JasperCompileManager.compileReport(new ClassPathResource("reports/payroll-schedules/" + template + ".jrxml").getInputStream());
            Map<String, Object> parameters = new HashMap<>();
            parameters.put("sal_mon", Month.of(batch.getSalMonth()).name().substring(0, 1) + Month.of(batch.getSalMonth()).name().substring(1).toLowerCase());
            parameters.put("sal_year", String.valueOf(batch.getSalYear()));
            parameters.put("region", "%");
            parameters.put("DOWNLOADED_BY", downloadedBy);
            List<Map<String, ?>> jasperRows = new ArrayList<>();
            jasperRows.addAll(rows(batch, type));
            JasperPrint print = JasperFillManager.fillReport(report, parameters, new JRMapCollectionDataSource(jasperRows));
            if (!excel) return JasperExportManager.exportReportToPdf(print);
            try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                JRXlsxExporter exporter = new JRXlsxExporter();
                exporter.setExporterInput(new SimpleExporterInput(print));
                exporter.setExporterOutput(new SimpleOutputStreamExporterOutput(out));
                exporter.exportReport();
                return out.toByteArray();
            }
        } catch (Exception ex) {
            throw new IllegalStateException("Could not render the " + type.name().replace('_', ' ') + " schedule: " + ex.getMessage(), ex);
        }
    }

    private List<Map<String, Object>> rows(PayrollBatch batch, PayrollReportService.ReportType type) {
        return records.findByBatch_Id(batch.getId()).stream().filter(record -> included(record, type))
                .sorted(Comparator.comparing(this::regionId, Comparator.nullsLast(Long::compareTo))
                        .thenComparing(PayrollMonthlyRecord::getLocCode, Comparator.nullsLast(String::compareTo))
                        .thenComparing(PayrollMonthlyRecord::getEmpCode))
                .map(record -> row(record, batch, type)).toList();
    }

    private boolean included(PayrollMonthlyRecord record, PayrollReportService.ReportType type) {
        return switch (type) {
            case CPF_SCHEDULE -> true;
            case INCOME_TAX_SCHEDULE -> head(record, INCOME_TAX).signum() != 0;
            case NPS_SCHEDULE -> head(record, NPS).signum() != 0 || stat(record, JNPS).signum() != 0;
            case PTAX_SCHEDULE -> head(record, PTAX).signum() != 0;
            case COOPERATIVE_SCHEDULE -> cooperativeTotal(record).signum() != 0;
            case RECREATION_CLUB_SCHEDULE -> head(record, RECREATION_CLUB).signum() != 0;
            default -> false;
        };
    }

    private Map<String, Object> row(PayrollMonthlyRecord record, PayrollBatch batch, PayrollReportService.ReportType type) {
        Employee employee = record.getEmployee();
        Map<String, Object> row = new HashMap<>();
        row.put("SAL_MONTH", Month.of(batch.getSalMonth()).name().substring(0, 1) + Month.of(batch.getSalMonth()).name().substring(1).toLowerCase());
        row.put("EMP_ID", record.getEmpCode()); row.put("NAME", employee.getFullName()); row.put("PF_ACCOUNT_NO", employee.getCpfAcNo());
        row.put("PAN_NO", employee.getPanNumber()); row.put("PRAN", employee.getPranNumber());
        row.put("DESCRIPTION", employee.getDesignation() == null ? record.getDesgnCode() : employee.getDesignation().getTitle());
        row.put("DESGN", employee.getDesignation() == null ? record.getDesgnCode() : employee.getDesignation().getTitle());
        row.put("LOC_CODE", record.getLocCode()); row.put("LOC", record.getLocCode()); row.put("REGION", region(record)); row.put("CO_CODE", "");
        row.put("CPF", head(record, CPF)); row.put("VPF", head(record, VPF)); row.put("JCPF", stat(record, JCPF).add(stat(record, ARREAR_JCPF)));
        row.put("PENSION", stat(record, PENSION)); row.put("CPFLOAN_PRIN", head(record, CPF_LOAN_PRINCIPAL)); row.put("CPFLOAN_INT", head(record, CPF_LOAN_INTEREST)); row.put("PF_EMU", salaryForCpfAndNps(record));
        row.put("E_NPS", head(record, NPS)); row.put("J_NPS", stat(record, JNPS)); row.put("NPS_PERCENT", npsPercentage(employee, batch)); row.put("TOT_NPS", head(record, NPS).add(stat(record, JNPS)));
        row.put("PTAX", head(record, PTAX)); row.put("CO_OPERATIVE", cooperativeTotal(record).intValue()); row.put("GROUP_INS", head(record, GROUP_INSURANCE).intValue());
        row.put("REC_CLUB", (type == PayrollReportService.ReportType.INCOME_TAX_SCHEDULE ? head(record, INCOME_TAX) : head(record, RECREATION_CLUB)).intValue());
        row.put("GROSS", record.getGrossAmount().intValue());
        return row;
    }

    private String region(PayrollMonthlyRecord record) { return record.getEmployee().getRegionalOffice() == null ? "Unassigned" : record.getEmployee().getRegionalOffice().getName(); }
    private Long regionId(PayrollMonthlyRecord record) { return record.getEmployee().getRegionalOffice() == null ? null : record.getEmployee().getRegionalOffice().getId(); }
    /** Common PF/NPS salary basis: Basic + CDA + IDA + arrear DA from the immutable payroll snapshot. */
    private BigDecimal salaryForCpfAndNps(PayrollMonthlyRecord record) {
        return head(record, BASIC).add(head(record, DA_CDA)).add(head(record, DA_IDA)).add(head(record, ARREAR_DA));
    }
    private BigDecimal npsPercentage(Employee employee, PayrollBatch batch) {
        return npsDeclarations.findByEmployee_IdAndFinancialYear(employee.getId(), batch.getFinancialYear())
                .filter(declaration -> "ACTIVE".equalsIgnoreCase(declaration.getStatus()))
                .filter(declaration -> declaration.getEffectiveFrom() == null || !declaration.getEffectiveFrom().isAfter(java.time.YearMonth.of(batch.getSalYear(), batch.getSalMonth()).atEndOfMonth()))
                .map(declaration -> declaration.getNpsPercentage()).orElse(BigDecimal.ZERO);
    }
    /** The legacy Co-operative schedule has one amount column; map every JCIECCS recovery head into it. */
    private BigDecimal cooperativeTotal(PayrollMonthlyRecord record) {
        return head(record, COOPERATIVE).add(head(record, 47)).add(head(record, 51)).add(head(record, 52))
                .add(head(record, 53)).add(head(record, 54)).add(head(record, 55)).add(head(record, 56));
    }
    private BigDecimal head(PayrollMonthlyRecord record, int count) { return heads.findByRecord_TranId(record.getTranId()).stream().filter(item -> item.getHeadCount() == count).map(PayrollMonthlyHeadItem::getAmount).findFirst().orElse(BigDecimal.ZERO); }
    private BigDecimal stat(PayrollMonthlyRecord record, int count) { return statutory.findByRecord_TranId(record.getTranId()).stream().filter(item -> item.getStatHeadCount() == count).map(PayrollMonthlyStatutoryItem::getAmount).findFirst().orElse(BigDecimal.ZERO); }
    private String template(PayrollReportService.ReportType type) { return switch (type) { case CPF_SCHEDULE -> "provident-fund"; case INCOME_TAX_SCHEDULE -> "income-tax"; case NPS_SCHEDULE -> "nps"; case PTAX_SCHEDULE -> "p-tax"; case COOPERATIVE_SCHEDULE -> "co-operative"; case RECREATION_CLUB_SCHEDULE -> "rec-club"; default -> throw new IllegalArgumentException("No schedule template for " + type); }; }
}
