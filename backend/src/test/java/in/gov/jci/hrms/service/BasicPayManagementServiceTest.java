package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.BasicPayEligibleIncrementEntry;
import in.gov.jci.hrms.dto.BasicPayGenerateOrderRequest;
import in.gov.jci.hrms.dto.BasicPayHistoryEntry;
import in.gov.jci.hrms.dto.BasicPayIncrementBatchSubmitRequest;
import in.gov.jci.hrms.dto.BasicPayIncrementBatchSummary;
import in.gov.jci.hrms.entity.BasicPayBatchOperationStatus;
import in.gov.jci.hrms.entity.BasicPayIncrementBatch;
import in.gov.jci.hrms.entity.BasicPayIncrementType;
import in.gov.jci.hrms.entity.Cadre;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeEmploymentCategory;
import in.gov.jci.hrms.entity.EmploymentCategory;
import in.gov.jci.hrms.entity.FixationReason;
import in.gov.jci.hrms.entity.Gender;
import in.gov.jci.hrms.entity.GradeScaleMaster;
import in.gov.jci.hrms.entity.MaritalStatus;
import in.gov.jci.hrms.entity.RegularPayFixation;
import in.gov.jci.hrms.entity.Salutation;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.repository.ApplicationUserRepository;
import in.gov.jci.hrms.repository.BasicPayIncrementBatchItemRepository;
import in.gov.jci.hrms.repository.BasicPayIncrementBatchRepository;
import in.gov.jci.hrms.repository.DailyAttendanceRepository;
import in.gov.jci.hrms.repository.EmployeeEmploymentCategoryRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.EmployeeServiceBookRepository;
import in.gov.jci.hrms.repository.GradeScaleMasterRepository;
import in.gov.jci.hrms.repository.RegularPayFixationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.when;

/**
 * eligibleForBatch()/register() are raw JdbcTemplate SQL with RowMapper lambdas, not worth
 * mocking a ResultSet for - see IncrementProcessingServiceTest's identical reasoning for
 * dueList(). This spies the service to stub eligibleForBatch() with fixed entries, so
 * submitBatch()/generateOrder()'s own logic (per-item fixation supersede, REGULAR/HELD typing,
 * server-side re-validation of selectability, order-generation gating) is verified against
 * mocked repositories.
 */
@ExtendWith(MockitoExtension.class)
class BasicPayManagementServiceTest {

    @Mock private JdbcTemplate jdbcTemplate;
    @Mock private EmployeeRepository employeeRepository;
    @Mock private EmployeeEmploymentCategoryRepository employmentCategoryRepository;
    @Mock private EmployeeServiceBookRepository serviceBookRepository;
    @Mock private RegularPayFixationRepository regularPayFixationRepository;
    @Mock private GradeScaleMasterRepository gradeScaleMasterRepository;
    @Mock private DailyAttendanceRepository dailyAttendanceRepository;
    @Mock private BasicPayIncrementBatchRepository batchRepository;
    @Mock private BasicPayIncrementBatchItemRepository batchItemRepository;
    @Mock private ApplicationUserRepository applicationUserRepository;

    @Spy
    private BasicPayManagementService service = new BasicPayManagementService(
            null, null, null, null, null, null, null, null, null, null, null, null, null);

    private Employee employee;
    private EmployeeEmploymentCategory category;
    private GradeScaleMaster scale;
    private RegularPayFixation currentFixation;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "jdbcTemplate", jdbcTemplate);
        ReflectionTestUtils.setField(service, "employeeRepository", employeeRepository);
        ReflectionTestUtils.setField(service, "employmentCategoryRepository", employmentCategoryRepository);
        ReflectionTestUtils.setField(service, "serviceBookRepository", serviceBookRepository);
        ReflectionTestUtils.setField(service, "regularPayFixationRepository", regularPayFixationRepository);
        ReflectionTestUtils.setField(service, "gradeScaleMasterRepository", gradeScaleMasterRepository);
        ReflectionTestUtils.setField(service, "dailyAttendanceRepository", dailyAttendanceRepository);
        ReflectionTestUtils.setField(service, "batchRepository", batchRepository);
        ReflectionTestUtils.setField(service, "batchItemRepository", batchItemRepository);
        ReflectionTestUtils.setField(service, "applicationUserRepository", applicationUserRepository);

        Department department = new Department("ENG", "Engineering");
        Designation designation = new Designation("Officer");
        employee = new Employee("2801", Salutation.MR, "Test", "Employee", Gender.MALE, LocalDate.of(1990, 3, 1),
                MaritalStatus.SINGLE, "ABCDE1234F", "CPF00001", "test@example.com", "9876543210", LocalDate.of(2010, 3, 15),
                department, designation);
        ReflectionTestUtils.setField(employee, "id", 100L);

        scale = new GradeScaleMaster("E3", Cadre.EXECUTIVE, 3, false, new BigDecimal("30000.00"), new BigDecimal("100000.00"));
        category = new EmployeeEmploymentCategory(employee, EmploymentCategory.REGULAR);
        category.setRegularBasicPay(new BigDecimal("61800.00"));
        currentFixation = new RegularPayFixation(employee, scale, new BigDecimal("61800.00"), LocalDate.of(2025, 9, 1));
    }

    private BasicPayIncrementBatch batchWithId(Long id) {
        BasicPayIncrementBatch batch = new BasicPayIncrementBatch("PENDING-x", 9, 2026, 7L, 1);
        ReflectionTestUtils.setField(batch, "id", id);
        return batch;
    }

    @Test
    void submitBatch_regularEligible_createsFixationServiceBookAndBatchItem() {
        BasicPayEligibleIncrementEntry entry = new BasicPayEligibleIncrementEntry(
                100L, "2801", "Test Employee", "E3", "Present on 2026-09-01", LocalDate.of(2026, 9, 1),
                LocalDate.of(2026, 9, 1), new BigDecimal("61800.00"), new BigDecimal("1850"), new BigDecimal("63650.00"),
                "REGULAR_ELIGIBLE", BasicPayIncrementType.REGULAR, true, null);
        doReturn(List.of(entry)).when(service).eligibleForBatch(9, 2026, null);
        when(employeeRepository.findById(100L)).thenReturn(Optional.of(employee));
        when(employmentCategoryRepository.findByEmployeeId(100L)).thenReturn(Optional.of(category));
        when(regularPayFixationRepository.findByEmployeeIdAndCurrentTrue(100L)).thenReturn(Optional.of(currentFixation));
        when(gradeScaleMasterRepository.findByScaleCode("E3")).thenReturn(Optional.of(scale));
        when(batchRepository.save(any())).thenAnswer(inv -> {
            BasicPayIncrementBatch batch = inv.getArgument(0);
            if (batch.getId() == null) ReflectionTestUtils.setField(batch, "id", 1L);
            return batch;
        });

        BasicPayIncrementBatchSummary response = service.submitBatch(
                new BasicPayIncrementBatchSubmitRequest(9, 2026, List.of(100L)), 7L);

        assertThat(response.batchNumber()).isEqualTo("INC-2026-09-000001");
        assertThat(category.getRegularBasicPay()).isEqualByComparingTo("63650.00");
        verify(regularPayFixationRepository).closeCurrentFixation(100L, LocalDate.of(2026, 8, 31));

        ArgumentCaptor<RegularPayFixation> fixationCaptor = ArgumentCaptor.forClass(RegularPayFixation.class);
        verify(regularPayFixationRepository).save(fixationCaptor.capture());
        assertThat(fixationCaptor.getValue().getFixationReason()).isEqualTo(FixationReason.ANNUAL_INCREMENT);
        assertThat(fixationCaptor.getValue().getGradeScale()).isEqualTo(scale);

        verify(serviceBookRepository).save(any());
        verify(batchItemRepository).save(any());

        ArgumentCaptor<BasicPayIncrementBatch> batchCaptor = ArgumentCaptor.forClass(BasicPayIncrementBatch.class);
        verify(batchRepository, times(3)).save(batchCaptor.capture());
        BasicPayIncrementBatch persistedCompletion = batchCaptor.getAllValues().get(2);
        assertThat(persistedCompletion.getStatus()).isEqualTo(BasicPayBatchOperationStatus.COMPLETED);
        assertThat(persistedCompletion.getServiceBookStatus()).isEqualTo(BasicPayBatchOperationStatus.COMPLETED);
        assertThat(persistedCompletion.getPayrollBasicStatus()).isEqualTo(BasicPayBatchOperationStatus.COMPLETED);
    }

    @Test
    void submitBatch_heldEligibleEmployee_isRecordedAsHeldType() {
        BasicPayEligibleIncrementEntry entry = new BasicPayEligibleIncrementEntry(
                100L, "2801", "Test Employee", "E3", "Absent on 2026-09-01; reported back on 2026-09-05",
                LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 5), new BigDecimal("61800.00"), new BigDecimal("1850"),
                new BigDecimal("63650.00"), "HELD_ELIGIBLE", BasicPayIncrementType.HELD, true, null);
        doReturn(List.of(entry)).when(service).eligibleForBatch(9, 2026, null);
        when(employeeRepository.findById(100L)).thenReturn(Optional.of(employee));
        when(employmentCategoryRepository.findByEmployeeId(100L)).thenReturn(Optional.of(category));
        when(regularPayFixationRepository.findByEmployeeIdAndCurrentTrue(100L)).thenReturn(Optional.of(currentFixation));
        when(gradeScaleMasterRepository.findByScaleCode("E3")).thenReturn(Optional.of(scale));
        when(batchRepository.save(any())).thenAnswer(inv -> {
            BasicPayIncrementBatch batch = inv.getArgument(0);
            if (batch.getId() == null) ReflectionTestUtils.setField(batch, "id", 2L);
            return batch;
        });

        BasicPayIncrementBatchSummary response = service.submitBatch(
                new BasicPayIncrementBatchSubmitRequest(9, 2026, List.of(100L)), 7L);

        assertThat(response.heldCount()).isEqualTo(1);
        assertThat(response.effectedCount()).isZero();
        // HELD effective date (the report-back day), not the increment month's 1st.
        verify(regularPayFixationRepository).closeCurrentFixation(100L, LocalDate.of(2026, 9, 4));
    }

    @Test
    void submitBatch_nonSelectableEmployeeIncluded_rejectsWholeRequest() {
        BasicPayEligibleIncrementEntry alreadyEffected = new BasicPayEligibleIncrementEntry(
                100L, "2801", "Test Employee", "E3", null, LocalDate.of(2026, 9, 1), null,
                new BigDecimal("63650.00"), BigDecimal.ZERO, new BigDecimal("63650.00"),
                "ALREADY_EFFECTED", null, false, "Annual increment already effected for 2026");
        doReturn(List.of(alreadyEffected)).when(service).eligibleForBatch(9, 2026, null);

        assertThatThrownBy(() -> service.submitBatch(new BasicPayIncrementBatchSubmitRequest(9, 2026, List.of(100L)), 7L))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ALREADY_EFFECTED");
        verify(regularPayFixationRepository, never()).save(any());
        verify(batchRepository, never()).save(any());
    }

    @Test
    void generateOrder_beforeBothPostBatchOpsComplete_throws() {
        BasicPayIncrementBatch batch = batchWithId(1L);
        when(batchRepository.findById(1L)).thenReturn(Optional.of(batch));

        assertThatThrownBy(() -> service.generateOrder(1L, new BasicPayGenerateOrderRequest("HR/INC/2026/001")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Service Book");
    }

    @Test
    void generateOrder_afterBothOpsComplete_stampsOrderReferenceOnFixationAndServiceBook() {
        BasicPayIncrementBatch batch = batchWithId(1L);
        batch.complete(1, 0);
        when(batchRepository.findById(1L)).thenReturn(Optional.of(batch));
        when(batchItemRepository.findByBatch_IdOrderByEmployee_EmployeeCodeAsc(1L)).thenReturn(List.of());

        BasicPayIncrementBatchSummary response = service.generateOrder(1L, new BasicPayGenerateOrderRequest("HR/INC/2026/001"));

        assertThat(response.orderReference()).isEqualTo("HR/INC/2026/001");
        assertThat(response.orderStatus()).isEqualTo(BasicPayBatchOperationStatus.COMPLETED);
    }

    @Test
    void generateOrder_alreadyGenerated_throws() {
        BasicPayIncrementBatch batch = batchWithId(1L);
        batch.complete(1, 0);
        batch.generateOrder("HR/INC/2026/001");
        when(batchRepository.findById(1L)).thenReturn(Optional.of(batch));

        assertThatThrownBy(() -> service.generateOrder(1L, new BasicPayGenerateOrderRequest("HR/INC/2026/002")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("already been generated");
    }

    @Test
    void generateOrder_unknownBatch_throwsNotFound() {
        when(batchRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.generateOrder(99L, new BasicPayGenerateOrderRequest("X")))
                .isInstanceOf(MasterDataNotFoundException.class);
    }

    @Test
    void history_mapsFixationReasonsToDisplayLabelsAndPairsOldWithNewBasic_descending() {
        RegularPayFixation initial = new RegularPayFixation(employee, scale, new BigDecimal("60000.00"), LocalDate.of(2025, 7, 1));
        initial.setFixationReason(FixationReason.INITIAL_FIXATION);
        RegularPayFixation increment = new RegularPayFixation(employee, scale, new BigDecimal("61800.00"), LocalDate.of(2026, 7, 1));
        increment.setFixationReason(FixationReason.ANNUAL_INCREMENT);
        increment.setOrderRefNo("HR/INC/2026/001");
        when(regularPayFixationRepository.findByEmployee_IdOrderByEffectiveFromAsc(100L)).thenReturn(List.of(initial, increment));

        List<BasicPayHistoryEntry> history = service.history(100L);

        assertThat(history).hasSize(2);
        assertThat(history.get(0).eventLabel()).isEqualTo("Pay Fixation due to Increment");
        assertThat(history.get(0).oldBasicPay()).isEqualByComparingTo("60000.00");
        assertThat(history.get(0).revisedBasicPay()).isEqualByComparingTo("61800.00");
        assertThat(history.get(0).sourceReference()).isEqualTo("HR/INC/2026/001");
        assertThat(history.get(1).eventLabel()).isEqualTo("Initial Fixation");
        assertThat(history.get(1).oldBasicPay()).isNull();
    }
}
