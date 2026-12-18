package in.gov.jci.hrms.service.pdf;

import in.gov.jci.hrms.dto.PayrollHeadLineResponse;
import in.gov.jci.hrms.entity.BankAccountStatus;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeBankAccount;
import in.gov.jci.hrms.entity.PayrollBatchStatus;
import in.gov.jci.hrms.entity.PayrollMonthlyRecord;
import in.gov.jci.hrms.entity.RegionalOffice;
import in.gov.jci.hrms.entity.RegularPayFixation;
import in.gov.jci.hrms.repository.EmployeeBankAccountRepository;
import in.gov.jci.hrms.repository.PayrollMonthlyRecordRepository;
import in.gov.jci.hrms.repository.RegionalOfficeRepository;
import in.gov.jci.hrms.repository.RegularPayFixationRepository;
import in.gov.jci.hrms.service.EssPayrollService;
import in.gov.jci.hrms.service.PayrollQueryService;
import in.gov.jci.hrms.util.AmountInWordsConverter;
import net.sf.jasperreports.engine.JasperCompileManager;
import net.sf.jasperreports.engine.JasperExportManager;
import net.sf.jasperreports.engine.JasperFillManager;
import net.sf.jasperreports.engine.JasperPrint;
import net.sf.jasperreports.engine.JasperReport;
import net.sf.jasperreports.engine.data.JRMapCollectionDataSource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.Month;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Renders the ESS salary slip from the imported JasperReports templates (reports/salary-slip/
 * Salary_slip.jrxml, with Salary_slip_YTD.jrxml as its compiled subreport) instead of generating a
 * generic PDF in code. Both templates originally embedded a live Oracle query and a hard-coded
 * {@code F:\Payroll\Letterhead.jpg} path - neither is executed or retained here: the SQL is blanked
 * out of the templates themselves (see the templates' own comments), the letterhead is the packaged
 * classpath resource streamed in via the {@code LETTERHEAD_STREAM} parameter, and every report field
 * is instead populated from a {@link JRMapCollectionDataSource} this class builds from the current
 * HRMS database for exactly the one (employee, tranId) pair being downloaded.
 *
 * <p>Access control is NOT re-implemented here - {@link EssPayrollService#loadOwnedDisbursedRecord}
 * (the same check the JSON detail endpoint uses) is the single gate: self-service, DISBURSED batches
 * only. This class only renders what that call already proved the caller may see.
 *
 * <h2>Field mapping</h2>
 * The templates' field catalog is a flat legacy Oracle schema (one row per EMP_SAL_DATA month) that
 * predates several real JCI HRMS heads and several ad-hoc legacy ones that have no HRMS equivalent at
 * all (Personal Pay, Special Pay, Washing Allowance, Shift Allowance proxy,
 * Special Earning 1, Union Subscription, Co-operative recovery, generic Adjustment Deduction,
 * Special Deduction 1/2) - those map to zero, which the template already renders as a blank/zero cell.
 * Two deliberate adaptations: the template has a single "IDA" field for Dearness Allowance regardless
 * of scale type, so CDA-scale DA (payroll head 7) is posted into that same field as IDA-scale DA (head
 * 8) would be - an employee is only ever on one scale type, so the two never collide; and GRADE/SCALE
 * (legacy designation-level scale label) are populated from the employee's own {@link RegularPayFixation}
 * grade scale as of the slip's month-end, the closest surviving concept.
 */
@Component
public class SalarySlipJasperReportService {

    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("dd-MM-yyyy");

    // Mirrors PayrollBatchComputationService's own HEAD_*/STAT_HEAD_* constants (payroll_salary_heads /
    // payroll_statutory_heads catalogs) - redeclared locally, matching this codebase's existing convention
    // of each report/consumer owning its own copy (see e.g. PayrollReportService).
    private static final int HEAD_BASIC = 1;
    private static final int HEAD_DA_CDA = 7;
    private static final int HEAD_DA_IDA = 8;
    private static final int HEAD_HRA = 9;
    private static final int HEAD_TRANSPORT = 10;
    private static final int HEAD_ARREAR_DA = 14;
    private static final int HEAD_PROCUREMENT_ALLOWANCE = 16;
    private static final int HEAD_ADJ_EARN = 17;
    private static final int HEAD_SPECIAL_CHARGE_ALLOWANCE = 18;
    private static final int HEAD_ENCASHMENT = 20;
    private static final int HEAD_REMOTE_AREA = 21;
    private static final int HEAD_CEA = 22;
    private static final int HEAD_ARREAR_TRANSPORT = 24;
    private static final int HEAD_CPF = 27;
    private static final int HEAD_ARREAR_CPF = 29;
    private static final int HEAD_CPFLOAN_PRIN = 30;
    private static final int HEAD_CPFLOAN_INT = 31;
    private static final int HEAD_TDS = 40;
    private static final int HEAD_RECREATION_CLUB = 42;
    private static final int HEAD_LWF = 43;
    private static final int HEAD_CAR_USE = 44;
    private static final int HEAD_GIS = 45;
    private static final int HEAD_JCIECCS_THRIFT = 47;
    private static final int HEAD_PTAX = 49;
    private static final int HEAD_JCIECCS_NONREFUNDABLE_PRINCIPAL = 51;
    private static final int HEAD_JCIECCS_TERM_PRIN = 52;
    private static final int HEAD_JCIECCS_TERM_INT = 53;
    private static final int HEAD_JCIECCS_EMCY_PRIN = 54;
    private static final int HEAD_JCIECCS_EMCY_INT = 55;
    private static final int HEAD_JCIECCS_NONREFUNDABLE_INTEREST = 56;
    private static final int HEAD_NPS = 62;
    private static final int STAT_HEAD_EMPLOYER_JCPF = 3;
    /** Employer CPF arrear, posted by IdaArrearComputationService alongside employee ARR_CPF (head 29). */
    private static final int STAT_HEAD_ARREAR_JCPF = 12;
    private static final int STAT_HEAD_EMPLOYER_PENSION = 4;
    private static final int STAT_HEAD_EMPLOYER_NPS = 15;
    private static final String EARNING = "EARNING";
    private static final String DEDUCTION = "DEDUCTION";
    private static final String STATUTORY = "STATUTORY";

    private final EssPayrollService essPayrollService;
    private final PayrollQueryService payrollQueryService;
    private final PayrollMonthlyRecordRepository recordRepository;
    private final EmployeeBankAccountRepository bankAccountRepository;
    private final RegularPayFixationRepository regularPayFixationRepository;
    private final RegionalOfficeRepository regionalOfficeRepository;

    private final JasperReport mainReport;
    private final JasperReport ytdReport;

    public SalarySlipJasperReportService(EssPayrollService essPayrollService, PayrollQueryService payrollQueryService,
                                          PayrollMonthlyRecordRepository recordRepository,
                                          EmployeeBankAccountRepository bankAccountRepository,
                                          RegularPayFixationRepository regularPayFixationRepository,
                                          RegionalOfficeRepository regionalOfficeRepository) {
        this.essPayrollService = essPayrollService;
        this.payrollQueryService = payrollQueryService;
        this.recordRepository = recordRepository;
        this.bankAccountRepository = bankAccountRepository;
        this.regularPayFixationRepository = regularPayFixationRepository;
        this.regionalOfficeRepository = regionalOfficeRepository;
        try {
            this.ytdReport = JasperCompileManager.compileReport(
                    new ClassPathResource("reports/salary-slip/Salary_slip_YTD.jrxml").getInputStream());
            this.mainReport = JasperCompileManager.compileReport(
                    new ClassPathResource("reports/salary-slip/Salary_slip.jrxml").getInputStream());
        } catch (Exception e) {
            throw new IllegalStateException("Could not compile the salary slip JasperReports templates", e);
        }
    }

    public byte[] generate(Long employeeId, Long tranId) {
        PayrollMonthlyRecord record = essPayrollService.loadOwnedDisbursedRecord(employeeId, tranId);
        return renderSlip(record);
    }

    /**
     * Payroll Workspace Reports & Distribution tab: HR/Finance generating a slip for ANY employee in a
     * batch, not just the caller's own - unlike {@link #generate}, this does NOT go through
     * {@link EssPayrollService#loadOwnedDisbursedRecord} (self-service ownership + DISBURSED-only gate),
     * since the caller here is HR/Finance staff, not the employee themselves, and a slip may legitimately
     * be generated before the batch reaches DISBURSED (e.g. for review). Access control is instead
     * PayrollBatchController's own VIEW role/permission check at the HTTP boundary - see
     * PayrollSalarySlipDispatchController.
     */
    public byte[] generateForBatchEmployee(Long batchId, Long employeeId) {
        PayrollMonthlyRecord record = recordRepository.findByBatch_IdAndEmployee_Id(batchId, employeeId)
                .orElseThrow(() -> new in.gov.jci.hrms.exception.MasterDataNotFoundException("Payroll Monthly Record for batch/employee", employeeId));
        return renderSlip(record);
    }

    private byte[] renderSlip(PayrollMonthlyRecord record) {
        Employee employee = record.getEmployee();
        List<PayrollHeadLineResponse> headLines = payrollQueryService.fullHeadLines(record.getTranId());

        Map<String, Object> row = buildRow(employee, record, headLines);
        Map<String, Object> ytdRow = buildYtdRow(employee, record);

        Map<String, Object> params = new HashMap<>();
        params.put("YTD_SUBREPORT", ytdReport);
        params.put("YTD_DATA_SOURCE", new JRMapCollectionDataSource(List.of(ytdRow)));
        try (InputStream letterhead = new ClassPathResource("reports/salary-slip/letterhead_241120.jpg").getInputStream()) {
            params.put("LETTERHEAD_STREAM", letterhead);
            JasperPrint print = JasperFillManager.fillReport(mainReport, params, new JRMapCollectionDataSource(List.of(row)));
            return JasperExportManager.exportReportToPdf(print);
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to load the salary slip letterhead resource", e);
        } catch (net.sf.jasperreports.engine.JRException e) {
            throw new IllegalStateException("Failed to render the salary slip report", e);
        }
    }

    private Map<String, Object> buildRow(Employee employee, PayrollMonthlyRecord record, List<PayrollHeadLineResponse> headLines) {
        LocalDate periodEnd = LocalDate.of(record.getYear(), record.getMonth(), 1);
        periodEnd = periodEnd.withDayOfMonth(periodEnd.lengthOfMonth());
        RegularPayFixation fixation = fixationAsOf(employee.getId(), periodEnd);
        EmployeeBankAccount bankAccount = bankAccountRepository
                .findByEmployeeIdAndPrimaryDisbursalTrueAndStatus(employee.getId(), BankAccountStatus.ACTIVE).orElse(null);

        Map<String, Object> row = new HashMap<>();
        row.put("MONTH_CHAR", Month.of(record.getMonth()).getDisplayName(TextStyle.FULL, Locale.ENGLISH));
        row.put("MONTH", BigDecimal.valueOf(record.getMonth()));
        row.put("YEAR", BigDecimal.valueOf(record.getYear()));
        row.put("TRAN_ID", BigDecimal.valueOf(record.getTranId()));
        row.put("FY", record.getBatch().getFinancialYear());
        row.put("EMP_ID", employee.getEmployeeCode());
        row.put("NAME", employee.getFullName());
        // `desgn_code` is a legacy payroll snapshot code (for example, 0706), not a
        // reader-friendly designation.  The employee master is authoritative for the
        // label shown on a newly generated slip.
        row.put("DESGN", employee.getDesignation() != null ? employee.getDesignation().getTitle() : record.getDesgnCode());
        row.put("DESGN_CODE", record.getDesgnCode());
        row.put("DEPT", employee.getDepartment() != null ? employee.getDepartment().getName() : "");
        row.put("PAY_PATTERN", record.getPayPattern());
        row.put("LOC_CODE", record.getLocCode());
        row.put("LOCATION", resolveLocation(record.getLocCode()));
        row.put("PF_ACCOUNT_NO", employee.getCpfAcNo());
        row.put("DATE_OF_JOINING", employee.getDateOfJoining() != null ? employee.getDateOfJoining().format(DATE_FORMAT) : "");
        row.put("BANK_NAME", bankAccount != null ? bankAccount.getBankName() : "");
        row.put("BANK_AC_NO", bankAccount != null ? bankAccount.getBankAccountNumber() : "");
        row.put("ENC_AC_NO", mask(bankAccount != null ? bankAccount.getBankAccountNumber() : null));
        row.put("BANK_IFSC", bankAccount != null ? bankAccount.getBankIfsc() : "");
        row.put("PAN_NO", employee.getPanNumber());
        row.put("ENC_PAN", mask(employee.getPanNumber()));
        row.put("UAN", employee.getUanNo());
        row.put("ENC_UAN", mask(employee.getUanNo()));
        row.put("PRAN", employee.getPranNumber());
        row.put("ENC_PRAN", mask(employee.getPranNumber()));
        row.put("GRADE", fixation != null ? fixation.getGradeScale().getScaleCode() : "");
        row.put("SCALE", fixation != null
                ? fixation.getGradeScale().getMinimumBasic().toPlainString() + "-" + fixation.getGradeScale().getMaximumBasic().toPlainString()
                : "");

        // Legacy ad-hoc heads/columns with no current HRMS equivalent - see this class's own javadoc.
        // Preserve declared types for legacy fields without a mapped HRMS salary head.
        // DA arrears and Special/Charge Allowance have real heads and are populated below.
        for (String noEquivalentAmount : List.of("PP", "SPL_PAY", "WASH_ALLOW", "OT", "SHIFTG_ALLOW",
                "SPL_EARN_1", "UNION_SUBS", "ADJ_DEDN", "SPL_DEDUC_1", "SPL_DEDUC_2",
                "VPF", "SCL_MIN", "SCL_MAX")) {
            row.put(noEquivalentAmount, BigDecimal.ZERO);
        }
        for (String noEquivalentText : List.of("TYPE", "SEX", "PHP", "CO_CODE", "RO_NAME")) {
            row.put(noEquivalentText, "");
        }
        row.put("DATE_OF_BIRTH", employee.getDateOfBirth() != null
                ? java.sql.Timestamp.valueOf(employee.getDateOfBirth().atStartOfDay()) : null);

        row.put("BASIC", head(headLines, HEAD_BASIC, EARNING));
        BigDecimal cda = head(headLines, HEAD_DA_CDA, EARNING);
        BigDecimal ida = head(headLines, HEAD_DA_IDA, EARNING);
        row.put("CDA", BigDecimal.ZERO);
        row.put("IDA", cda.signum() != 0 ? cda : ida);
        row.put("ARR_DA", head(headLines, HEAD_ARREAR_DA, EARNING));
        row.put("HRA", head(headLines, HEAD_HRA, EARNING));
        row.put("RMT_AREA_ALLOW", head(headLines, HEAD_REMOTE_AREA, EARNING));
        // The template has one transport line, so include its separately posted arrear head.
        row.put("TRANS_ALLOW", head(headLines, HEAD_TRANSPORT, EARNING).add(head(headLines, HEAD_ARREAR_TRANSPORT, EARNING)));
        row.put("PROC_ALLOW", head(headLines, HEAD_PROCUREMENT_ALLOWANCE, EARNING));
        row.put("ADJ_EARN", head(headLines, HEAD_ADJ_EARN, EARNING));
        row.put("SPL_CHG_ALLOW", head(headLines, HEAD_SPECIAL_CHARGE_ALLOWANCE, EARNING));
        row.put("ENCASH_AMT", head(headLines, HEAD_ENCASHMENT, EARNING));
        row.put("CEA", head(headLines, HEAD_CEA, EARNING));

        // The legacy template provides one CPF line.  Arrear CPF is the same employee CPF
        // deduction carried under its own salary head, so it must be shown with regular CPF.
        row.put("CPF", cpfDeductionTotal(headLines));
        row.put("E_NPS", head(headLines, HEAD_NPS, DEDUCTION));
        row.put("CPFLOAN_PRIN", head(headLines, HEAD_CPFLOAN_PRIN, DEDUCTION));
        row.put("CPFLOAN_INT", head(headLines, HEAD_CPFLOAN_INT, DEDUCTION));
        row.put("P_TAX", head(headLines, HEAD_PTAX, DEDUCTION));
        row.put("I_TAX", head(headLines, HEAD_TDS, DEDUCTION));
        row.put("REC_CLUB", head(headLines, HEAD_RECREATION_CLUB, DEDUCTION));
        row.put("LWF", head(headLines, HEAD_LWF, DEDUCTION));
        row.put("CAR_USE", head(headLines, HEAD_CAR_USE, DEDUCTION));
        row.put("GROUP_INS", head(headLines, HEAD_GIS, DEDUCTION));
        row.put("THRIFT_FUND", head(headLines, HEAD_JCIECCS_THRIFT, DEDUCTION));
        row.put("TERMLOAN_PRIN", head(headLines, HEAD_JCIECCS_TERM_PRIN, DEDUCTION));
        row.put("TERMLOAN_INT", head(headLines, HEAD_JCIECCS_TERM_INT, DEDUCTION));
        row.put("EMCYLOAN_PRIN", head(headLines, HEAD_JCIECCS_EMCY_PRIN, DEDUCTION));
        row.put("EMCYLOAN_INT", head(headLines, HEAD_JCIECCS_EMCY_INT, DEDUCTION));
        row.put("CO_OPERATIVE", jcieccsDeductionTotal(headLines));

        BigDecimal jcpf = employerCpfTotal(headLines);
        BigDecimal pension = head(headLines, STAT_HEAD_EMPLOYER_PENSION, STATUTORY);
        BigDecimal jNps = head(headLines, STAT_HEAD_EMPLOYER_NPS, STATUTORY);
        row.put("JCPF", jcpf);
        row.put("PENSION", pension);
        row.put("J_NPS", jNps);
        row.put("EMPL_CONT", jcpf.add(pension).add(jNps));

        BigDecimal gross = record.getGrossAmount() != null ? record.getGrossAmount() : BigDecimal.ZERO;
        BigDecimal totalDeductions = record.getTotalDeductions() != null ? record.getTotalDeductions() : BigDecimal.ZERO;
        BigDecimal net = record.getNetAmount() != null ? record.getNetAmount() : gross.subtract(totalDeductions);
        row.put("GROSS", gross);
        row.put("TOT_DEDUC", totalDeductions);
        row.put("NET_EARNING", net);
        row.put("AMOUNT_WORD", net.signum() >= 0 ? AmountInWordsConverter.toWords(net) : "");
        return row;
    }

    /**
     * Sums every disbursed month in the same financial year through the slip's calendar month.
     * Database transaction IDs are generated identifiers, not chronological payroll keys (notably
     * for historical imports), so they must never be used to determine the YTD cutoff.
     */
    private Map<String, Object> buildYtdRow(Employee employee, PayrollMonthlyRecord current) {
        String financialYear = current.getBatch().getFinancialYear();
        BigDecimal gross = BigDecimal.ZERO;
        BigDecimal itax = BigDecimal.ZERO;
        BigDecimal cpf = BigDecimal.ZERO;
        BigDecimal eNps = BigDecimal.ZERO;
        BigDecimal jcpf = BigDecimal.ZERO;
        BigDecimal pension = BigDecimal.ZERO;
        BigDecimal jNps = BigDecimal.ZERO;

        for (PayrollMonthlyRecord r : recordRepository.findByEmployee_IdAndBatch_StatusOrderByYearDescMonthDesc(employee.getId(), PayrollBatchStatus.DISBURSED)) {
            if (!financialYear.equals(r.getBatch().getFinancialYear()) || isAfterPayrollMonth(r, current)) {
                continue;
            }
            gross = gross.add(r.getGrossAmount() != null ? r.getGrossAmount() : BigDecimal.ZERO);
            List<PayrollHeadLineResponse> lines = payrollQueryService.fullHeadLines(r.getTranId());
            itax = itax.add(head(lines, HEAD_TDS, DEDUCTION));
            cpf = cpf.add(cpfDeductionTotal(lines));
            eNps = eNps.add(head(lines, HEAD_NPS, DEDUCTION));
            jcpf = jcpf.add(employerCpfTotal(lines));
            pension = pension.add(head(lines, STAT_HEAD_EMPLOYER_PENSION, STATUTORY));
            jNps = jNps.add(head(lines, STAT_HEAD_EMPLOYER_NPS, STATUTORY));
        }

        Map<String, Object> row = new HashMap<>();
        row.put("YTD_GROSS", gross);
        row.put("YTD_ITAX", itax);
        row.put("YTD_CPF", cpf);
        row.put("YTD_ENPS", eNps);
        row.put("YTD_JCPF", jcpf);
        row.put("YTD_PENSION", pension);
        row.put("YTD_JNPS", jNps);
        return row;
    }

    private boolean isAfterPayrollMonth(PayrollMonthlyRecord candidate, PayrollMonthlyRecord current) {
        return candidate.getYear() > current.getYear()
                || (candidate.getYear() == current.getYear() && candidate.getMonth() > current.getMonth());
    }

    private RegularPayFixation fixationAsOf(Long employeeId, LocalDate periodEnd) {
        RegularPayFixation applicable = null;
        for (RegularPayFixation f : regularPayFixationRepository.findByEmployee_IdOrderByEffectiveFromAsc(employeeId)) {
            if (f.getEffectiveFrom().isAfter(periodEnd)) {
                continue;
            }
            applicable = f;
        }
        return applicable;
    }

    private String resolveLocation(String locCode) {
        if (locCode == null || locCode.isBlank()) {
            return "";
        }
        String code = locCode.strip();
        var exact = regionalOfficeRepository.findByCode(code);
        if (exact.isPresent()) {
            return exact.get().getCode() + "-" + exact.get().getName();
        }
        // Numeric legacy imports can lose leading zeros (November "1" versus master "01").
        // Resolve business codes only, never database IDs or the employee's current posting.
        if (code.matches("[0-9]+")) {
            String numericCode = code.replaceFirst("^0+(?!$)", "");
            var matches = regionalOfficeRepository.findAll().stream()
                    .filter(office -> office.getCode() != null && office.getCode().matches("[0-9]+"))
                    .filter(office -> office.getCode().replaceFirst("^0+(?!$)", "").equals(numericCode))
                    .toList();
            if (matches.size() == 1) {
                RegionalOffice office = matches.getFirst();
                return office.getCode() + "-" + office.getName();
            }
        }
        return code;
    }

    private BigDecimal head(List<PayrollHeadLineResponse> lines, int headCount, String category) {
        return lines.stream()
                .filter(l -> l.headCount() == headCount && category.equals(l.category()))
                .map(PayrollHeadLineResponse::amount)
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(BigDecimal.ZERO);
    }

    /** The legacy salary-slip template exposes one Co-Op line, while HRMS keeps the JCIECCS thrift and loan components separately. */
    private BigDecimal jcieccsDeductionTotal(List<PayrollHeadLineResponse> lines) {
        return lines.stream()
                .filter(line -> DEDUCTION.equals(line.category()))
                .filter(line -> List.of(HEAD_JCIECCS_THRIFT, HEAD_JCIECCS_NONREFUNDABLE_PRINCIPAL,
                        HEAD_JCIECCS_TERM_PRIN, HEAD_JCIECCS_TERM_INT, HEAD_JCIECCS_EMCY_PRIN,
                        HEAD_JCIECCS_EMCY_INT, HEAD_JCIECCS_NONREFUNDABLE_INTEREST).contains(line.headCount()))
                .map(PayrollHeadLineResponse::amount)
                .filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private BigDecimal cpfDeductionTotal(List<PayrollHeadLineResponse> lines) {
        return head(lines, HEAD_CPF, DEDUCTION).add(head(lines, HEAD_ARREAR_CPF, DEDUCTION));
    }

    /** The single employer-CPF line combines the regular JCPF and its arrear counterpart. */
    private BigDecimal employerCpfTotal(List<PayrollHeadLineResponse> lines) {
        return head(lines, STAT_HEAD_EMPLOYER_JCPF, STATUTORY).add(head(lines, STAT_HEAD_ARREAR_JCPF, STATUTORY));
    }

    /** Last 4 characters visible, the rest masked with 'X' - mirrors the templates' own ENC_* masking (e.g. ENC_PAN, ENC_AC_NO). */
    private String mask(String value) {
        if (value == null || value.isBlank()) {
            return "";
        }
        int length = value.length();
        return length <= 4 ? value : "X".repeat(length - 4) + value.substring(length - 4);
    }
}
