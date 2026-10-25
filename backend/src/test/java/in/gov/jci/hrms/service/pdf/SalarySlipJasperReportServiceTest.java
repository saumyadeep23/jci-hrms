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
}
