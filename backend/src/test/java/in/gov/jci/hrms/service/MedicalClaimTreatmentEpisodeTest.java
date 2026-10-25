package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.MedicalClaimDraftRequest;
import in.gov.jci.hrms.dto.MedicalClaimResponse;
import in.gov.jci.hrms.dto.MedicalClaimTreatmentEpisodeRequest;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.Gender;
import in.gov.jci.hrms.entity.MaritalStatus;
import in.gov.jci.hrms.entity.ReimbursementClaimStatus;
import in.gov.jci.hrms.entity.Salutation;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** MED-3: treatment-episode fields on MedicalClaim - DRAFT-only, own-claim-only. */
@SpringBootTest
@Transactional
class MedicalClaimTreatmentEpisodeTest {

    @Autowired private MedicalClaimPortalService portalService;
    @Autowired private EmployeeRepository employeeRepository;
    @Autowired private DepartmentRepository departmentRepository;
    @Autowired private DesignationRepository designationRepository;

    private Employee employee;
    private Long claimId;

    @BeforeEach
    void setUp() {
        Department department = departmentRepository.save(new Department("MCTE", "Medical Claim Treatment Episode Test Dept"));
        Designation designation = designationRepository.save(new Designation("Medical Claim Treatment Episode Test Officer"));

        employee = employeeRepository.save(new Employee("EMP-MCTE-1", Salutation.MR, "Claimant", "One", Gender.MALE,
                LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE, "AAAAA1111A", "CPFMCTE1", "mcte1@example.com", "9000000001",
                LocalDate.now().minusYears(5), department, designation));

        claimId = portalService.createDraft(employee.getEmployeeCode(), new MedicalClaimDraftRequest(null)).id();
    }

    @Test
    void updatesTreatmentEpisodeFieldsWhileDraft() {
        MedicalClaimResponse updated = portalService.updateTreatmentEpisode(claimId, employee.getEmployeeCode(),
                new MedicalClaimTreatmentEpisodeRequest("Viral fever and dehydration", "Kolkata",
                        LocalDate.of(2026, 9, 20), LocalDate.of(2026, 9, 28), false));

        assertThat(updated.treatmentDescription()).isEqualTo("Viral fever and dehydration");
        assertThat(updated.illnessLocation()).isEqualTo("Kolkata");
        assertThat(updated.treatmentStartDate()).isEqualTo(LocalDate.of(2026, 9, 20));
        assertThat(updated.treatmentCompletionDate()).isEqualTo(LocalDate.of(2026, 9, 28));
        assertThat(updated.continuingTreatment()).isFalse();
    }

    @Test
    void completionDateBeforeStartDateIsRejected() {
        assertThatThrownBy(() -> portalService.updateTreatmentEpisode(claimId, employee.getEmployeeCode(),
                new MedicalClaimTreatmentEpisodeRequest("Fever", "Kolkata",
                        LocalDate.of(2026, 9, 28), LocalDate.of(2026, 9, 20), false)))
                .isInstanceOf(BusinessRuleViolationException.class);
    }

    @Test
    void treatmentEpisodeCannotBeEditedOnceSubmitted() {
        portalService.requireOwnedClaim(claimId, employee.getEmployeeCode()).setStatus(ReimbursementClaimStatus.SUBMITTED);

        assertThatThrownBy(() -> portalService.updateTreatmentEpisode(claimId, employee.getEmployeeCode(),
                new MedicalClaimTreatmentEpisodeRequest("Fever", "Kolkata", null, null, false)))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("cannot be edited");
    }
}
