package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.MedicalRateLookupResponse;
import in.gov.jci.hrms.dto.MedicalRateMasterRequest;
import in.gov.jci.hrms.dto.MedicalRateMasterResponse;
import in.gov.jci.hrms.entity.Cadre;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.Gender;
import in.gov.jci.hrms.entity.GradeScaleMaster;
import in.gov.jci.hrms.entity.MaritalStatus;
import in.gov.jci.hrms.entity.MedicalRateCategory;
import in.gov.jci.hrms.entity.MedicalRateMasterStatus;
import in.gov.jci.hrms.entity.Salutation;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.GradeScaleMasterRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Transactional
class MedicalRateMasterServiceTest {

    @Autowired private MedicalRateMasterService service;
    @Autowired private EmployeeRepository employeeRepository;
    @Autowired private DepartmentRepository departmentRepository;
    @Autowired private DesignationRepository designationRepository;
    @Autowired private GradeScaleMasterRepository gradeScaleMasterRepository;

    private Employee maker;
    private Employee checker;
    private GradeScaleMaster scaleE2;

    @BeforeEach
    void setUp() {
        Department department = departmentRepository.save(new Department("MRMT", "Medical Rate Master Test Dept"));
        Designation designation = designationRepository.save(new Designation("Medical Rate Master Test Officer"));

        maker = employeeRepository.save(new Employee("EMP-MRMT-1", Salutation.MR, "Maker", "One", Gender.MALE,
                LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE, "AAAAA1111A", "CPFMRMT1", "mrmt1@example.com", "9000000001",
                LocalDate.now().minusYears(5), department, designation));
        checker = employeeRepository.save(new Employee("EMP-MRMT-2", Salutation.MR, "Checker", "One", Gender.MALE,
                LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE, "BBBBB2222B", "CPFMRMT2", "mrmt2@example.com", "9000000002",
                LocalDate.now().minusYears(5), department, designation));
        scaleE2 = gradeScaleMasterRepository.save(new GradeScaleMaster("E2-MRMT", Cadre.EXECUTIVE, 999, false,
                new BigDecimal("50000"), new BigDecimal("90000")));
    }

    private MedicalRateMasterRequest request(String itemCode, Long gradeScaleId, BigDecimal amount) {
        return request(itemCode, "MRI Brain", gradeScaleId, amount);
    }

    private MedicalRateMasterRequest request(String itemCode, String itemName, Long gradeScaleId, BigDecimal amount) {
        return new MedicalRateMasterRequest(MedicalRateCategory.INVESTIGATION, itemCode, itemName, gradeScaleId,
                "PER_TEST", amount, null, null, null, "JCI Medical Book New Rate 2025 - Annex - A & B.pdf", "12", null,
                LocalDate.of(2026, 4, 1), null);
    }

    @Test
    void submitCreatesPendingReviewVersionOne() {
        MedicalRateMasterResponse created = service.submit(request("MRI_BRAIN", scaleE2.getId(), new BigDecimal("5000")),
                maker.getId());

        assertThat(created.status()).isEqualTo(MedicalRateMasterStatus.PENDING_REVIEW);
        assertThat(created.version()).isEqualTo(1);
        assertThat(created.submittedById()).isEqualTo(maker.getId());
        assertThat(created.reviewedById()).isNull();
    }

    @Test
    void makerCannotApproveOwnSubmission() {
        MedicalRateMasterResponse created = service.submit(request("MRI_BRAIN", scaleE2.getId(), new BigDecimal("5000")),
                maker.getId());

        assertThatThrownBy(() -> service.approve(created.id(), "looks fine", maker.getId()))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("cannot also review it");
    }

    @Test
    void approveActivatesAndSupersedesPriorActive() {
        MedicalRateMasterResponse first = service.submit(request("MRI_BRAIN", scaleE2.getId(), new BigDecimal("5000")),
                maker.getId());
        MedicalRateMasterResponse firstApproved = service.approve(first.id(), "ok", checker.getId());
        assertThat(firstApproved.status()).isEqualTo(MedicalRateMasterStatus.ACTIVE);

        MedicalRateMasterResponse second = service.submit(request("MRI_BRAIN", scaleE2.getId(), new BigDecimal("5500")),
                maker.getId());
        assertThat(second.version()).isEqualTo(2);
        MedicalRateMasterResponse secondApproved = service.approve(second.id(), "revised", checker.getId());
        assertThat(secondApproved.status()).isEqualTo(MedicalRateMasterStatus.ACTIVE);

        MedicalRateMasterResponse firstAfterSupersede = service.getById(first.id());
        assertThat(firstAfterSupersede.status()).isEqualTo(MedicalRateMasterStatus.SUPERSEDED);
        assertThat(firstAfterSupersede.supersededById()).isEqualTo(second.id());
    }

    @Test
    void rejectRequiresRemarks() {
        MedicalRateMasterResponse created = service.submit(request("MRI_BRAIN", scaleE2.getId(), new BigDecimal("5000")),
                maker.getId());

        assertThatThrownBy(() -> service.reject(created.id(), "  ", checker.getId()))
                .isInstanceOf(BusinessRuleViolationException.class);

        MedicalRateMasterResponse rejected = service.reject(created.id(), "Rate not yet verified against source PDF", checker.getId());
        assertThat(rejected.status()).isEqualTo(MedicalRateMasterStatus.REJECTED);
    }

    @Test
    void lookupNeverReturnsAPendingReviewRow() {
        service.submit(request("CBC_TEST", "CBC (Complete Blood Count)", scaleE2.getId(), new BigDecimal("300")), maker.getId());

        assertThat(service.lookup(MedicalRateCategory.INVESTIGATION, scaleE2.getId(), "CBC")).isEmpty();
    }

    @Test
    void lookupOnlyReturnsActiveRowsApplicableToGrade() {
        MedicalRateMasterResponse pending = service.submit(
                request("CBC_TEST", "CBC (Complete Blood Count)", scaleE2.getId(), new BigDecimal("300")), maker.getId());
        service.approve(pending.id(), "ok", checker.getId());

        List<MedicalRateLookupResponse> afterApproval =
                service.lookup(MedicalRateCategory.INVESTIGATION, scaleE2.getId(), "CBC");
        assertThat(afterApproval).hasSize(1);
        assertThat(afterApproval.get(0).itemCode()).isEqualTo("CBC_TEST");
        assertThat(afterApproval.get(0).gradeScaleCode()).isEqualTo("E2-MRMT");
    }

    @Test
    void lookupAppliesToAllGradesWhenRowHasNoGradeScale() {
        MedicalRateMasterResponse pending = service.submit(
                request("SPECTACLES_CEILING", "Spectacles ceiling", null, new BigDecimal("3000")), maker.getId());
        service.approve(pending.id(), "ok", checker.getId());

        List<MedicalRateLookupResponse> found =
                service.lookup(MedicalRateCategory.INVESTIGATION, scaleE2.getId(), "spectacles");
        assertThat(found).hasSize(1);
        assertThat(found.get(0).gradeScaleCode()).isEqualTo("ALL_GRADES");
    }

    @Test
    void listByStatusDefaultsToPendingReview() {
        service.submit(request("MRI_BRAIN", scaleE2.getId(), new BigDecimal("5000")), maker.getId());
        assertThat(service.listByStatus(MedicalRateMasterStatus.PENDING_REVIEW, PageRequest.of(0, 10)).getTotalElements())
                .isEqualTo(1);
    }

    @Test
    void blankSearchReturnsEveryApplicableActiveRateWithoutBinaryNullBinding() {
        var own = service.submit(request("BLANK_OWN", "MRI Brain", scaleE2.getId(), new BigDecimal("5000")), maker.getId());
        var universal = service.submit(request("BLANK_ALL", "CBC", null, new BigDecimal("300")), maker.getId());
        service.approve(own.id(), "verified", checker.getId());
        service.approve(universal.id(), "verified", checker.getId());
        service.submit(request("BLANK_PENDING", "Pending", null, BigDecimal.ONE), maker.getId());
        var otherScale = gradeScaleMasterRepository.save(new GradeScaleMaster("OTHER-MRMT", Cadre.EXECUTIVE, 998, false,
                new BigDecimal("50000"), new BigDecimal("90000")));
        var other = service.submit(request("BLANK_OTHER", "Other grade", otherScale.getId(), BigDecimal.ONE), maker.getId());
        service.approve(other.id(), "verified", checker.getId());
        for (String term : new String[]{null, "", "   "}) {
            assertThat(service.lookup(MedicalRateCategory.INVESTIGATION, scaleE2.getId(), term))
                    .extracting(MedicalRateLookupResponse::itemCode).containsExactly("BLANK_OWN", "BLANK_ALL");
        }
        assertThat(service.lookup(MedicalRateCategory.INVESTIGATION, scaleE2.getId(), " mRi "))
                .extracting(MedicalRateLookupResponse::itemCode).containsExactly("BLANK_OWN");
    }

    @Test
    void selfLookupDerivesGradeAndMissingGradeReturnsOnlyUniversalRates() {
        maker.getDesignation().setGradeScale(scaleE2);
        designationRepository.saveAndFlush(maker.getDesignation());
        var own = service.submit(request("SELF_OWN", scaleE2.getId(), BigDecimal.TEN), maker.getId());
        var universal = service.submit(request("SELF_ALL", null, BigDecimal.ONE), maker.getId());
        service.approve(own.id(), "verified", checker.getId());
        service.approve(universal.id(), "verified", checker.getId());
        assertThat(service.lookupForEmployee(MedicalRateCategory.INVESTIGATION, maker.getId(), null))
                .extracting(MedicalRateLookupResponse::itemCode).containsExactly("SELF_OWN", "SELF_ALL");
        maker.getDesignation().setGradeScale(null);
        designationRepository.saveAndFlush(maker.getDesignation());
        assertThat(service.lookupForEmployee(MedicalRateCategory.INVESTIGATION, maker.getId(), ""))
                .extracting(MedicalRateLookupResponse::itemCode).containsExactly("SELF_ALL");
        assertThatThrownBy(() -> service.lookupForEmployee(MedicalRateCategory.INVESTIGATION, null, ""))
                .isInstanceOf(BusinessRuleViolationException.class);
    }

    @Test
    void blankSearchKeepsCategoryAndEffectiveDateFilters() {
        LocalDate today = LocalDate.now(java.time.ZoneId.of("Asia/Kolkata"));
        var future = service.submit(new MedicalRateMasterRequest(MedicalRateCategory.INVESTIGATION,
                "FUTURE_LOOKUP", "Future", null, "PER_TEST", BigDecimal.ONE, null, null, null,
                "Test source", "1", null, today.plusDays(1), null), maker.getId());
        var expired = service.submit(new MedicalRateMasterRequest(MedicalRateCategory.INVESTIGATION,
                "EXPIRED_LOOKUP", "Expired", null, "PER_TEST", BigDecimal.ONE, null, null, null,
                "Test source", "1", null, today.minusDays(3), today.minusDays(1)), maker.getId());
        service.approve(future.id(), "verified", checker.getId());
        service.approve(expired.id(), "verified", checker.getId());
        assertThat(service.lookup(MedicalRateCategory.INVESTIGATION, null, null)).isEmpty();
        assertThat(service.lookup(MedicalRateCategory.SPECTACLES, null, "")).isEmpty();
    }
}
