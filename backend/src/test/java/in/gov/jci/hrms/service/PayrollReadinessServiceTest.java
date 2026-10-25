package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.PaymentReadyItemResponse;
import in.gov.jci.hrms.dto.PayrollReadinessResponse;
import in.gov.jci.hrms.dto.PayrollReadinessResponse.ReadinessItem;
import in.gov.jci.hrms.dto.PayrollReadinessResponse.ReadinessStatus;
import in.gov.jci.hrms.entity.ArrearBillBatchStatus;
import in.gov.jci.hrms.entity.CityClass;
import in.gov.jci.hrms.entity.CpfLoanApplication;
import in.gov.jci.hrms.entity.CpfLoanApplicationStatus;
import in.gov.jci.hrms.entity.CpfLoanRecoveryPhase;
import in.gov.jci.hrms.entity.CpfLoanType;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.DeputationDirection;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeDeputationRecord;
import in.gov.jci.hrms.entity.EmployeeStatus;
import in.gov.jci.hrms.entity.EmployeeSuspensionNec;
import in.gov.jci.hrms.entity.EmployeeSuspensionRecord;
import in.gov.jci.hrms.entity.GradeScaleMaster;
import in.gov.jci.hrms.entity.Cadre;
import in.gov.jci.hrms.entity.PayOption;
import in.gov.jci.hrms.entity.PaymentChannel;
import in.gov.jci.hrms.entity.RegionalOffice;
import in.gov.jci.hrms.entity.RegularPayFixation;
import in.gov.jci.hrms.entity.ScaleType;
import in.gov.jci.hrms.repository.ArrearBillLineRepository;
import in.gov.jci.hrms.repository.CpfLoanApplicationRepository;
import in.gov.jci.hrms.repository.CpfLoanRecoveryPolicyRepository;
import in.gov.jci.hrms.repository.DaRateHistoryRepository;
import in.gov.jci.hrms.repository.EmployeeDeputationRecordRepository;
import in.gov.jci.hrms.repository.EmployeeNpsDeclarationRepository;
import in.gov.jci.hrms.repository.EmployeeQuarterAllotmentRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.EmployeeSuspensionNecRepository;
import in.gov.jci.hrms.repository.EmployeeSuspensionRecordRepository;
import in.gov.jci.hrms.repository.EmployeeVehicleAllotmentRepository;
import in.gov.jci.hrms.repository.JciEccsCollectionBatchRepository;
import in.gov.jci.hrms.repository.JciEccsMemberRepository;
import in.gov.jci.hrms.repository.PayrollBatchRepository;
import in.gov.jci.hrms.repository.PayrollHraRateRepository;
import in.gov.jci.hrms.repository.PayrollMovementInputRepository;
import in.gov.jci.hrms.repository.PayrollStatutoryParameterRepository;
import in.gov.jci.hrms.repository.ProcurementAllowanceRateRepository;
import in.gov.jci.hrms.repository.PtaxSlabRepository;
import in.gov.jci.hrms.repository.RegularPayFixationRepository;
import in.gov.jci.hrms.repository.StateMasterRepository;
import in.gov.jci.hrms.repository.TransportAllowanceRateRepository;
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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/**
 * Covers the three real BLOCKER paths this checklist mirrors from {@link PayrollBatchComputationService}
 * (missing DA rate, missing HRA rate, missing CPF loan recovery policy with a recoverable loan), plus
 * the attendance gate's corrected drill-down URL and a couple of representative WARNING rows.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PayrollReadinessServiceTest {

    @Mock private AttendancePeriodService attendancePeriodService;
    @Mock private ClaimsBillWorkspaceService claimsBillWorkspaceService;
    @Mock private EmployeeRepository employeeRepository;
    @Mock private RegularPayFixationRepository regularPayFixationRepository;
    @Mock private DaRateHistoryRepository daRateHistoryRepository;
    @Mock private PayrollHraRateRepository payrollHraRateRepository;
    @Mock private TransportAllowanceRateRepository transportAllowanceRateRepository;
    @Mock private ProcurementAllowanceRateRepository procurementAllowanceRateRepository;
    @Mock private PtaxSlabRepository ptaxSlabRepository;
    @Mock private StateMasterRepository stateMasterRepository;
    @Mock private PayrollStatutoryParameterRepository payrollStatutoryParameterRepository;
    @Mock private EmployeeNpsDeclarationRepository npsDeclarationRepository;
    @Mock private EmployeeQuarterAllotmentRepository quarterAllotmentRepository;
    @Mock private EmployeeVehicleAllotmentRepository vehicleAllotmentRepository;
    @Mock private CpfLoanApplicationRepository cpfLoanApplicationRepository;
    @Mock private CpfLoanRecoveryPolicyRepository cpfLoanRecoveryPolicyRepository;
    @Mock private JciEccsCollectionBatchRepository jciEccsCollectionBatchRepository;
    @Mock private JciEccsMemberRepository jciEccsMemberRepository;
    @Mock private PayrollBatchRepository payrollBatchRepository;
    @Mock private EmployeeDeputationRecordRepository deputationRecordRepository;
    @Mock private EmployeeSuspensionRecordRepository suspensionRecordRepository;
    @Mock private EmployeeSuspensionNecRepository suspensionNecRepository;
    @Mock private ArrearBillLineRepository arrearBillLineRepository;
    @Mock private PayrollMovementInputRepository payrollMovementInputRepository;

    private PayrollReadinessService service;
    private Employee employee;
    private RegularPayFixation fixation;
    private GradeScaleMaster gradeScale;
    private static final int CYCLE_YEAR = 2026;
    private static final int CYCLE_MONTH = 8;
    private static final LocalDate PERIOD_END = LocalDate.of(2026, 8, 31);

    @BeforeEach
    void setUp() {
        service = new PayrollReadinessService(attendancePeriodService, claimsBillWorkspaceService, employeeRepository,
                regularPayFixationRepository, daRateHistoryRepository, payrollHraRateRepository, transportAllowanceRateRepository,
                procurementAllowanceRateRepository, ptaxSlabRepository, stateMasterRepository, payrollStatutoryParameterRepository,
                npsDeclarationRepository, quarterAllotmentRepository, vehicleAllotmentRepository, cpfLoanApplicationRepository,
                cpfLoanRecoveryPolicyRepository, jciEccsCollectionBatchRepository, jciEccsMemberRepository, payrollBatchRepository, deputationRecordRepository,
                suspensionRecordRepository, suspensionNecRepository, arrearBillLineRepository, payrollMovementInputRepository);

        Department department = new Department("ENG", "Engineering");
        Designation designation = new Designation("Manager");
        RegionalOffice office = new RegionalOffice("HO", "Head Office", "West Bengal", CityClass.Z, true);
        employee = new Employee("EMP-001", "Asha", "Rao", "asha.rao@example.com", LocalDate.of(2020, 1, 15), department, designation);
        ReflectionTestUtils.setField(employee, "id", 1L);
        employee.setStatus(EmployeeStatus.ACTIVE);
        employee.setRegionalOffice(office);

        gradeScale = new GradeScaleMaster("E2", Cadre.EXECUTIVE, 2, false, new BigDecimal("50000.00"), new BigDecimal("80000.00"));
        ReflectionTestUtils.setField(gradeScale, "id", 5L);
        gradeScale.setScaleType(ScaleType.IDA);
        fixation = new RegularPayFixation(employee, gradeScale, new BigDecimal("50000.00"), LocalDate.of(2020, 1, 15));

        // Happy-path defaults - every check resolves READY/NOT_APPLICABLE unless a test overrides it.
        when(attendancePeriodService.status(CYCLE_YEAR, CYCLE_MONTH)).thenReturn(
                new AttendancePeriodService.Status(null, true, 1, 10L, null, false, 0, false, 0, null));
        when(employeeRepository.findByStatus(EmployeeStatus.ACTIVE)).thenReturn(List.of(employee));
        when(regularPayFixationRepository.findByEmployeeIdInAndCurrentTrue(List.of(1L))).thenReturn(List.of(fixation));
        when(daRateHistoryRepository.findTopByScaleTypeAndActiveTrueAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(any(), any()))
                .thenReturn(Optional.of(new in.gov.jci.hrms.entity.DaRateHistory(ScaleType.IDA, LocalDate.of(2020, 4, 1), new BigDecimal("17.00"), true)));
        when(payrollHraRateRepository.findActiveOn(PERIOD_END)).thenReturn(
                List.of(new in.gov.jci.hrms.entity.PayrollHraRate("Z", new BigDecimal("10.00"), BigDecimal.ZERO, LocalDate.of(2020, 1, 1), null, null)));
        when(transportAllowanceRateRepository.findByGradeScale_IdAndCityClassOrderByEffectiveFromDesc(anyLong(), anyString())).thenReturn(List.of());
        when(ptaxSlabRepository.findByStateCodeOrderBySlabMinAsc(anyString())).thenReturn(List.of());
        when(stateMasterRepository.findByStateNameIgnoreCase(anyString())).thenReturn(Optional.empty());
        when(payrollStatutoryParameterRepository.findByEffectiveToIsNullOrderByParamKeyAsc()).thenReturn(List.of());
        when(quarterAllotmentRepository.findByStatus(any())).thenReturn(List.of());
        when(vehicleAllotmentRepository.findByStatus(any())).thenReturn(List.of());
        when(cpfLoanApplicationRepository.findByStatusInOrderByCreatedAtDesc(any())).thenReturn(List.of());
        when(jciEccsCollectionBatchRepository.findByPayrollRunId(anyString())).thenReturn(Optional.empty());
        when(jciEccsMemberRepository.findByMembershipStatus(any())).thenReturn(List.of());
        when(payrollBatchRepository.findBySalMonthAndSalYear(CYCLE_MONTH, CYCLE_YEAR)).thenReturn(Optional.empty());
        when(deputationRecordRepository.findAllActiveDeputations(any())).thenReturn(List.of());
        when(suspensionRecordRepository.findByStatus(any())).thenReturn(List.of());
        when(arrearBillLineRepository.findByPaymentChannelAndPayrollBatchIsNullAndBatch_Status(any(), any())).thenReturn(List.of());
        when(payrollMovementInputRepository.findByPayYearAndPayMonthOrderByCreatedAtAsc(anyInt(), anyInt())).thenReturn(List.of());
        when(claimsBillWorkspaceService.listPaymentReady()).thenReturn(List.of());
    }

    private ReadinessItem item(PayrollReadinessResponse response, String code) {
        return response.items().stream().filter(i -> i.code().equals(code)).findFirst()
                .orElseThrow(() -> new AssertionError("No readiness item with code " + code));
    }

    @Test
    void assess_allHealthy_allowsCalculation() {
        PayrollReadinessResponse response = service.assess(CYCLE_YEAR, CYCLE_MONTH);

        assertThat(response.calculationAllowed()).isTrue();
        assertThat(response.items()).noneMatch(i -> i.status() == ReadinessStatus.BLOCKER);
    }

    @Test
    void assess_attendanceNotFinalised_isBlockerWithFixedDrillDown() {
        when(attendancePeriodService.status(CYCLE_YEAR, CYCLE_MONTH)).thenReturn(
                new AttendancePeriodService.Status(null, false, null, null, null, false, 0, false, 0, null));

        PayrollReadinessResponse response = service.assess(CYCLE_YEAR, CYCLE_MONTH);

        ReadinessItem attendance = item(response, "ATTENDANCE_PERIOD_NOT_FINALISED");
        assertThat(attendance.status()).isEqualTo(ReadinessStatus.BLOCKER);
        // The corrected route: a real page (AttendancePeriodPage, /attendance/periods) that reads ?year=&month=,
        // not the old "/attendance/period-finalisation" which matched no frontend route at all.
        assertThat(attendance.drillDownUrl()).isEqualTo("/attendance/periods?year=2026&month=8");
        assertThat(response.calculationAllowed()).isFalse();
    }

    @Test
    void assess_noDaRateForScaleTypeInUse_isBlocker() {
        when(daRateHistoryRepository.findTopByScaleTypeAndActiveTrueAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(any(), any()))
                .thenReturn(Optional.empty());

        PayrollReadinessResponse response = service.assess(CYCLE_YEAR, CYCLE_MONTH);

        ReadinessItem daRate = item(response, "DA_RATE_MASTER");
        assertThat(daRate.status()).isEqualTo(ReadinessStatus.BLOCKER);
        assertThat(daRate.affectedEmployeeCount()).isEqualTo(1);
        assertThat(response.calculationAllowed()).isFalse();
    }

    @Test
    void assess_noHraRateForCityClassInUse_isBlocker() {
        when(payrollHraRateRepository.findActiveOn(PERIOD_END)).thenReturn(List.of());

        PayrollReadinessResponse response = service.assess(CYCLE_YEAR, CYCLE_MONTH);

        ReadinessItem hraRate = item(response, "HRA_RATE_MASTER");
        assertThat(hraRate.status()).isEqualTo(ReadinessStatus.BLOCKER);
        assertThat(response.calculationAllowed()).isFalse();
    }

    @Test
    void assess_activeEmployeeWithoutPayFixation_isWarning() {
        when(regularPayFixationRepository.findByEmployeeIdInAndCurrentTrue(List.of(1L))).thenReturn(List.of());

        PayrollReadinessResponse response = service.assess(CYCLE_YEAR, CYCLE_MONTH);

        ReadinessItem noFixation = item(response, "ACTIVE_EMPLOYEES_NO_PAY_FIXATION");
        assertThat(noFixation.status()).isEqualTo(ReadinessStatus.WARNING);
        assertThat(noFixation.affectedEmployeeCount()).isEqualTo(1);
        // Missing a pay fixation silently skips the employee rather than aborting the batch, so it must
        // never block "Proceed to Bill Preparation" by itself.
        assertThat(response.calculationAllowed()).isTrue();
    }

    @Test
    void assess_recoverableCpfLoanWithNoCurrentPolicy_isBlocker() {
        CpfLoanApplication loan = new CpfLoanApplication("CPFL/2026/1", employee, CpfLoanType.REFUNDABLE_LOAN, "Home repair", new BigDecimal("50000"));
        loan.setStatus(CpfLoanApplicationStatus.DISBURSED);
        loan.setRecoveryPhase(CpfLoanRecoveryPhase.PRINCIPAL);
        loan.setDisbursedAt(LocalDate.of(2026, 6, 15).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant());
        when(cpfLoanApplicationRepository.findByStatusInOrderByCreatedAtDesc(List.of(CpfLoanApplicationStatus.DISBURSED)))
                .thenReturn(List.of(loan));
        when(cpfLoanRecoveryPolicyRepository.findByEffectiveToIsNull()).thenReturn(Optional.empty());

        PayrollReadinessResponse response = service.assess(CYCLE_YEAR, CYCLE_MONTH);

        ReadinessItem cpfLoan = item(response, "CPF_LOAN_RECOVERY_READINESS");
        assertThat(cpfLoan.status()).isEqualTo(ReadinessStatus.BLOCKER);
        assertThat(response.calculationAllowed()).isFalse();
    }

    @Test
    void assess_activeDeputationAllowanceCase_isReadyWithCount() {
        EmployeeDeputationRecord deputation = new EmployeeDeputationRecord(employee, DeputationDirection.DEPUTATION_OUT,
                "Ministry of X", "GOVT", "Delhi", false, LocalDate.of(2026, 1, 1), LocalDate.of(2027, 1, 1),
                PayOption.PARENT_CADRE_BASIC_PLUS_DEP_ALLOWANCE, employee);
        when(deputationRecordRepository.findAllActiveDeputations(PERIOD_END)).thenReturn(List.of(deputation));

        PayrollReadinessResponse response = service.assess(CYCLE_YEAR, CYCLE_MONTH);

        ReadinessItem deputationItem = item(response, "DEPUTATION_ALLOWANCE_CONFIG");
        assertThat(deputationItem.status()).isEqualTo(ReadinessStatus.READY);
        assertThat(deputationItem.affectedEmployeeCount()).isEqualTo(1);
        assertThat(response.calculationAllowed()).isTrue();
    }

    @Test
    void assess_suspendedEmployeeWithUnverifiedNec_isWarning() {
        EmployeeSuspensionRecord suspension = new EmployeeSuspensionRecord(employee, "SUSP/1", LocalDate.of(2026, 1, 1),
                LocalDate.of(2026, 1, 1), "HO", employee);
        ReflectionTestUtils.setField(suspension, "id", 9L);
        when(suspensionRecordRepository.findByStatus(any())).thenReturn(List.of(suspension));
        when(suspensionNecRepository.findBySuspension_IdAndSalMonthAndSalYear(9L, CYCLE_MONTH, CYCLE_YEAR)).thenReturn(Optional.empty());

        PayrollReadinessResponse response = service.assess(CYCLE_YEAR, CYCLE_MONTH);

        ReadinessItem nec = item(response, "SUSPENSION_NEC_VERIFICATION");
        assertThat(nec.status()).isEqualTo(ReadinessStatus.WARNING);
        assertThat(nec.affectedEmployeeCount()).isEqualTo(1);
        assertThat(response.calculationAllowed()).isTrue();
    }

    @Test
    void assess_suspendedEmployeeWithVerifiedNec_isReady() {
        EmployeeSuspensionRecord suspension = new EmployeeSuspensionRecord(employee, "SUSP/1", LocalDate.of(2026, 1, 1),
                LocalDate.of(2026, 1, 1), "HO", employee);
        ReflectionTestUtils.setField(suspension, "id", 9L);
        EmployeeSuspensionNec nec = new EmployeeSuspensionNec(suspension, employee, CYCLE_MONTH, CYCLE_YEAR);
        nec.setVerified(true);
        when(suspensionRecordRepository.findByStatus(any())).thenReturn(List.of(suspension));
        when(suspensionNecRepository.findBySuspension_IdAndSalMonthAndSalYear(9L, CYCLE_MONTH, CYCLE_YEAR)).thenReturn(Optional.of(nec));

        PayrollReadinessResponse response = service.assess(CYCLE_YEAR, CYCLE_MONTH);

        assertThat(item(response, "SUSPENSION_NEC_VERIFICATION").status()).isEqualTo(ReadinessStatus.READY);
    }

    @Test
    void assess_tadaClaimAwaitingChannelDecision_isWarning() {
        when(claimsBillWorkspaceService.listPaymentReady()).thenReturn(List.of(
                new PaymentReadyItemResponse("TADA_REIMBURSEMENT", 11L, 1L, "EMP-001", "Asha Rao",
                        new BigDecimal("1500.00"), "TADA/1", "APPROVED_BY_FINANCE", true, null)));

        PayrollReadinessResponse response = service.assess(CYCLE_YEAR, CYCLE_MONTH);

        ReadinessItem tada = item(response, "TADA_REIMBURSEMENT");
        assertThat(tada.status()).isEqualTo(ReadinessStatus.WARNING);
        assertThat(tada.affectedEmployeeCount()).isEqualTo(1);
    }

    @Test
    void assess_arrearLineRoutedToSalaryBatch_isReadyWithTotal() {
        in.gov.jci.hrms.entity.ArrearBillBatch arrearBatch = new in.gov.jci.hrms.entity.ArrearBillBatch(
                in.gov.jci.hrms.entity.ArrearBillType.PROMOTION, "ORDER/1", LocalDate.of(2026, 1, 1),
                LocalDate.of(2026, 1, 1), LocalDate.of(2026, 6, 30), employee);
        ReflectionTestUtils.setField(arrearBatch, "status", ArrearBillBatchStatus.ROUTED);
        in.gov.jci.hrms.entity.ArrearBillLine line = new in.gov.jci.hrms.entity.ArrearBillLine(arrearBatch, employee,
                new BigDecimal("1000"), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, "BANK_TRANSFER", PaymentChannel.SALARY_BATCH);
        when(arrearBillLineRepository.findByPaymentChannelAndPayrollBatchIsNullAndBatch_Status(PaymentChannel.SALARY_BATCH, ArrearBillBatchStatus.ROUTED))
                .thenReturn(List.of(line));

        PayrollReadinessResponse response = service.assess(CYCLE_YEAR, CYCLE_MONTH);

        ReadinessItem arrears = item(response, "ARREAR_BILL_ITEMS");
        assertThat(arrears.status()).isEqualTo(ReadinessStatus.READY);
        assertThat(arrears.affectedEmployeeCount()).isEqualTo(1);
    }
}
