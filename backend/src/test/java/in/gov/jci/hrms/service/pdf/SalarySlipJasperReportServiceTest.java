package in.gov.jci.hrms.service.pdf;

import in.gov.jci.hrms.dto.PayrollHeadLineResponse;
import in.gov.jci.hrms.entity.BankAccountStatus;
import in.gov.jci.hrms.entity.Cadre;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeBankAccount;
import in.gov.jci.hrms.entity.EmployeeStatus;
import in.gov.jci.hrms.entity.GradeScaleMaster;
import in.gov.jci.hrms.entity.PayrollBatch;
import in.gov.jci.hrms.entity.PayrollBatchStatus;
import in.gov.jci.hrms.entity.PayrollMonthlyRecord;
import in.gov.jci.hrms.entity.RegularPayFixation;
import in.gov.jci.hrms.entity.ScaleType;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.EmployeeBankAccountRepository;
import in.gov.jci.hrms.repository.PayrollMonthlyRecordRepository;
import in.gov.jci.hrms.repository.RegionalOfficeRepository;
import in.gov.jci.hrms.repository.RegularPayFixationRepository;
import in.gov.jci.hrms.service.EssPayrollService;
import in.gov.jci.hrms.service.PayrollQueryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;

/**
 * End-to-end check that the imported Salary_slip.jrxml/Salary_slip_YTD.jrxml templates - with their
 * legacy embedded Oracle SQL blanked out and the hard-coded letterhead path replaced by the packaged
 * classpath resource - actually fill and export to a real PDF from an in-memory datasource built here,
 * exactly as EssPayrollController's download action will drive it. Access control itself is
 * EssPayrollService's own responsibility (reused unchanged), so this only re-confirms it's wired in.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class SalarySlipJasperReportServiceTest {
    @Test
    void novemberNumericLocationResolvesToTheZeroPaddedBusinessCode() {
        var office = new in.gov.jci.hrms.entity.RegionalOffice("01", "Head Office Kolkata", "West Bengal",
                in.gov.jci.hrms.entity.CityClass.X, true);
        when(regionalOfficeRepository.findAll()).thenReturn(List.of(office));
        assertThat((String) ReflectionTestUtils.invokeMethod(service, "resolveLocation", "1"))
                .isEqualTo("01-Head Office Kolkata");
        assertThat((String) ReflectionTestUtils.invokeMethod(service, "resolveLocation", " 1 "))
                .isEqualTo("01-Head Office Kolkata");
    }

    @Test
    void exactOctoberLocationKeepsItsFullLabel() {
        var office = new in.gov.jci.hrms.entity.RegionalOffice("01", "Head Office Kolkata", "West Bengal",
                in.gov.jci.hrms.entity.CityClass.X, true);
        when(regionalOfficeRepository.findByCode("01")).thenReturn(Optional.of(office));
        assertThat((String) ReflectionTestUtils.invokeMethod(service, "resolveLocation", "01"))
                .isEqualTo("01-Head Office Kolkata");
    }

    @Test
    void ambiguousNumericLocationIsNotGuessed() {
        var first = new in.gov.jci.hrms.entity.RegionalOffice("01", "First office", "West Bengal",
                in.gov.jci.hrms.entity.CityClass.X, true);
        var second = new in.gov.jci.hrms.entity.RegionalOffice("001", "Another office", "West Bengal",
                in.gov.jci.hrms.entity.CityClass.X, true);
        when(regionalOfficeRepository.findAll()).thenReturn(List.of(first, second));
        assertThat((String) ReflectionTestUtils.invokeMethod(service, "resolveLocation", "1")).isEqualTo("1");
    }

    @Mock private PayrollQueryService payrollQueryService;
    @Mock private PayrollMonthlyRecordRepository recordRepository;
    @Mock private EmployeeBankAccountRepository bankAccountRepository;
    @Mock private RegularPayFixationRepository regularPayFixationRepository;
    @Mock private RegionalOfficeRepository regionalOfficeRepository;

    private EssPayrollService essPayrollService;
    private SalarySlipJasperReportService service;
    private Employee employee;
    private PayrollMonthlyRecord record;

    @BeforeEach
    void setUp() {
        essPayrollService = new EssPayrollService(recordRepository, payrollQueryService);
        service = new SalarySlipJasperReportService(essPayrollService, payrollQueryService, recordRepository,
                bankAccountRepository, regularPayFixationRepository, regionalOfficeRepository);

        Department department = new Department("ENG", "Engineering");
        Designation designation = new Designation("Manager");
        employee = new Employee("EMP-001", "Asha", "Rao", "asha.rao@example.com", LocalDate.of(2020, 1, 15), department, designation);
        ReflectionTestUtils.setField(employee, "id", 1L);
        employee.setStatus(EmployeeStatus.ACTIVE);
        employee.setPanNumber("ABCDE1234F");
        employee.setCpfAcNo("CPF12345");

        PayrollBatch batch = new PayrollBatch("BATCH-2026-08", 8, 2026, "2026-2027");
        batch.setStatus(PayrollBatchStatus.DISBURSED);
        ReflectionTestUtils.setField(batch, "id", 100L);

        record = new PayrollMonthlyRecord(batch, employee, employee.getEmployeeCode(), 8, 2026,
                "HO", "Manager", "Z", "IDA", 31);
        record.setGrossAmount(new BigDecimal("65000.00"));
        record.setTotalDeductions(new BigDecimal("15000.00"));
        record.setNetAmount(new BigDecimal("50000.00"));
        ReflectionTestUtils.setField(record, "tranId", 500L);

        when(recordRepository.findById(500L)).thenReturn(Optional.of(record));
        when(recordRepository.findByEmployee_IdAndBatch_StatusOrderByYearDescMonthDesc(1L, PayrollBatchStatus.DISBURSED))
                .thenReturn(List.of(record));
        when(payrollQueryService.fullHeadLines(500L)).thenReturn(List.of(
                new PayrollHeadLineResponse(1, "BASIC", "Basic Pay", "EARNING", new BigDecimal("40000")),
                new PayrollHeadLineResponse(8, "IDA", "Dearness Allowance", "EARNING", new BigDecimal("5000")),
                new PayrollHeadLineResponse(27, "CPF", "Contributory Provident Fund", "DEDUCTION", new BigDecimal("5400")),
                new PayrollHeadLineResponse(29, "ARR_CPF", "Arrear Contributory Provident Fund", "DEDUCTION", new BigDecimal("600")),
                new PayrollHeadLineResponse(40, "I_TAX", "Income Tax (TDS)", "DEDUCTION", new BigDecimal("2000")),
                new PayrollHeadLineResponse(4, "PENSION", "Pension Fund", "STATUTORY", new BigDecimal("1200"))));
        when(bankAccountRepository.findByEmployeeIdAndPrimaryDisbursalTrueAndStatus(1L, BankAccountStatus.ACTIVE))
                .thenReturn(Optional.of(new EmployeeBankAccount(employee, "SBI", "Main Branch", "1234567890123456", "SBIN0000001")));

        GradeScaleMaster gradeScale = new GradeScaleMaster("E2", Cadre.EXECUTIVE, 2, false, new BigDecimal("50000.00"), new BigDecimal("80000.00"));
        gradeScale.setScaleType(ScaleType.IDA);
        RegularPayFixation fixation = new RegularPayFixation(employee, gradeScale, new BigDecimal("50000.00"), LocalDate.of(2020, 1, 15));
        when(regularPayFixationRepository.findByEmployee_IdOrderByEffectiveFromAsc(1L)).thenReturn(List.of(fixation));
        when(regionalOfficeRepository.findByCode(any())).thenReturn(Optional.empty());
    }

    @Test
    void generate_ownedDisbursedSlip_rendersANonTrivialPdf() {
        byte[] pdf = service.generate(1L, 500L);

        assertThat(pdf).isNotEmpty();
        assertThat(pdf.length).isGreaterThan(1000);
        // %PDF magic bytes - confirms JasperExportManager actually produced a PDF, not an empty/broken stream.
        assertThat(new String(pdf, 0, 4, java.nio.charset.StandardCharsets.US_ASCII)).isEqualTo("%PDF");
    }

    @Test
    void generate_slipBelongingToAnotherEmployee_isRejected() {
        assertThatThrownBy(() -> service.generate(999L, 500L)).isInstanceOf(BusinessRuleViolationException.class);
    }

    @Test
    void generate_notYetDisbursedBatch_isRejected() {
        record.getBatch().setStatus(PayrollBatchStatus.HR_FINALIZED);
        assertThatThrownBy(() -> service.generate(1L, 500L)).isInstanceOf(BusinessRuleViolationException.class);
    }

    @Test
    void ytd_usesPayrollMonthRatherThanGeneratedTransactionId() {
        PayrollBatch septemberBatch = new PayrollBatch("BATCH-2026-09", 9, 2026, "2026-2027");
        septemberBatch.setStatus(PayrollBatchStatus.DISBURSED);
        PayrollMonthlyRecord september = new PayrollMonthlyRecord(septemberBatch, employee, employee.getEmployeeCode(), 9, 2026,
                "HO", "0706", "Z", "IDA", 30);
        september.setGrossAmount(new BigDecimal("99000.00"));
        ReflectionTestUtils.setField(september, "tranId", 100L); // deliberately lower than August's ID

        when(recordRepository.findByEmployee_IdAndBatch_StatusOrderByYearDescMonthDesc(1L, PayrollBatchStatus.DISBURSED))
                .thenReturn(List.of(september, record));

        @SuppressWarnings("unchecked")
        java.util.Map<String, Object> ytd = ReflectionTestUtils.invokeMethod(service, "buildYtdRow", employee, record);

        assertThat(ytd.get("YTD_GROSS")).isEqualTo(new BigDecimal("65000.00"));
    }

    @Test
    void salarySlipCombinesArrearCpfWithRegularCpf() {
        @SuppressWarnings("unchecked")
        java.util.Map<String, Object> row = ReflectionTestUtils.invokeMethod(service, "buildRow", employee, record,
                payrollQueryService.fullHeadLines(500L));

        assertThat(row.get("CPF")).isEqualTo(new BigDecimal("6000"));
    }

    @Test
    void salarySlipMapsDaArrearsWithoutChangingTheImportedGrossOrNet() {
        var lines = new java.util.ArrayList<>(payrollQueryService.fullHeadLines(500L));
        lines.add(new PayrollHeadLineResponse(14, "ARR_DA", "DA arrears", "EARNING", new BigDecimal("6789.12")));
        @SuppressWarnings("unchecked")
        java.util.Map<String, Object> row = ReflectionTestUtils.invokeMethod(service, "buildRow", employee, record, lines);
        assertThat(row.get("ARR_DA")).isEqualTo(new BigDecimal("6789.12"));
        assertThat(row.get("GROSS")).isEqualTo(new BigDecimal("65000.00"));
        assertThat(row.get("NET_EARNING")).isEqualTo(new BigDecimal("50000.00"));
        assertThat(record.getGrossAmount()).isEqualByComparingTo("65000");
        assertThat(record.getNetAmount()).isEqualByComparingTo("50000");
    }

    @Test
    void generatedPdfActuallyDisplaysImportedDaArrears() throws Exception {
        var lines = new java.util.ArrayList<>(payrollQueryService.fullHeadLines(500L));
        lines.add(new PayrollHeadLineResponse(14, "ARR_DA", "DA arrears", "EARNING", new BigDecimal("6789.12")));
        when(payrollQueryService.fullHeadLines(500L)).thenReturn(lines);
        ReflectionTestUtils.setField(record.getBatch(), "historicalImportId", 4L);
        try (var pdf = org.apache.pdfbox.Loader.loadPDF(service.generate(1L, 500L))) {
            String text = new org.apache.pdfbox.text.PDFTextStripper().getText(pdf);
            assertThat(text).contains("ARR. DA").containsPattern("6,?789\\.12");
        }
    }

    @Test
    void missingDaArrearsStayZeroAndDeductionHeadFourteenDoesNotBecomeAnEarning() {
        @SuppressWarnings("unchecked")
        java.util.Map<String, Object> row = ReflectionTestUtils.invokeMethod(service, "buildRow", employee, record,
                List.of(new PayrollHeadLineResponse(14, "OTHER", "Other category", "DEDUCTION", new BigDecimal("123"))));
        assertThat(row.get("ARR_DA")).isEqualTo(BigDecimal.ZERO);
    }

    @Test
    void salarySlipIncludesTaCpfAndJcpfArrearsInTheirRespectiveTotals() {
        var lines = List.of(
                new PayrollHeadLineResponse(10, "TRANS_ALLOW", "Transport", "EARNING", new BigDecimal("3600")),
                new PayrollHeadLineResponse(24, "ARR_TA", "Arrear TA", "EARNING", new BigDecimal("720")),
                new PayrollHeadLineResponse(27, "CPF", "CPF", "DEDUCTION", new BigDecimal("5000")),
                new PayrollHeadLineResponse(29, "ARR_CPF", "Arrear CPF", "DEDUCTION", new BigDecimal("600")),
                new PayrollHeadLineResponse(3, "JCPF", "JCPF", "STATUTORY", new BigDecimal("4000")),
                new PayrollHeadLineResponse(12, "ARR_JCPF", "Arrear JCPF", "STATUTORY", new BigDecimal("600")));
        @SuppressWarnings("unchecked")
        java.util.Map<String, Object> row = ReflectionTestUtils.invokeMethod(service, "buildRow", employee, record, lines);
        assertThat(row.get("TRANS_ALLOW")).isEqualTo(new BigDecimal("4320"));
        assertThat(row.get("CPF")).isEqualTo(new BigDecimal("5600"));
        assertThat(row.get("JCPF")).isEqualTo(new BigDecimal("4600"));
        assertThat(row.get("GROSS")).isEqualTo(record.getGrossAmount());
        assertThat(row.get("TOT_DEDUC")).isEqualTo(record.getTotalDeductions());
    }

    @Test
    void octoberImportedSlipMapsSpecialChargeAllowanceToHead18AndRendersIt() throws Exception {
        ReflectionTestUtils.setField(record, "month", 10);
        ReflectionTestUtils.setField(record.getBatch(), "historicalImportId", 4L);
        var lines = new java.util.ArrayList<>(payrollQueryService.fullHeadLines(500L));
        lines.add(new PayrollHeadLineResponse(18, "SPL/CHG ALLOW", "Special/Charge Allowance", "EARNING", new BigDecimal("1234.56")));
        lines.add(new PayrollHeadLineResponse(19, "TEA_ALLOW", "Tea Allowance", "EARNING", new BigDecimal("999.99")));
        when(payrollQueryService.fullHeadLines(500L)).thenReturn(lines);
        @SuppressWarnings("unchecked")
        java.util.Map<String, Object> row = ReflectionTestUtils.invokeMethod(service, "buildRow", employee, record, lines);
        assertThat(row.get("SPL_CHG_ALLOW")).isEqualTo(new BigDecimal("1234.56"));
        assertThat(row.get("GROSS")).isEqualTo(record.getGrossAmount());
        try (var pdf = org.apache.pdfbox.Loader.loadPDF(service.generate(1L, 500L))) {
            String text = new org.apache.pdfbox.text.PDFTextStripper().getText(pdf);
            assertThat(text).contains("October").containsPattern("SPL\\s*/\\s*CHG ALLOW").containsPattern("1,?234\\.56");
        }
    }
}
