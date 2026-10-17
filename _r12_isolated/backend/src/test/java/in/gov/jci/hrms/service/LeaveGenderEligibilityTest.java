package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.Gender;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * TRANSGENDER is treated as OTHER by gender-restricted leave rules until HR issues a separate transgender-specific rule:
 * the rule compares the employee's gender NAME with the rule's MALE / FEMALE requirement, so TRANSGENDER (like OTHER and
 * PREFER_NOT_TO_SAY) satisfies neither, and MALE / FEMALE behave exactly as before.
 */
class LeaveGenderEligibilityTest {

    private final LeavePolicyService service = Mockito.mock(LeavePolicyService.class, Mockito.withSettings().defaultAnswer(Mockito.CALLS_REAL_METHODS));

    private void checkGender(Gender gender, String required) {
        Employee employee = mock(Employee.class);
        when(employee.getGender()).thenReturn(gender);
        LeavePolicyRepository.Rule rule = mock(LeavePolicyRepository.Rule.class);
        when(rule.genderRequired()).thenReturn(required);
        when(rule.sourceClause()).thenReturn("Leave Rules cl. 1");
        ReflectionTestUtils.invokeMethod(service, "checkGender", employee, rule);
    }

    @Test
    void transgender_isTreatedLikeOther_forFemaleRestrictedLeave() {
        assertThatThrownBy(() -> checkGender(Gender.TRANSGENDER, "FEMALE"))
                .isInstanceOf(LeavePolicyService.PolicyViolation.class)
                .hasMessageContaining("admissible to female staff only");
        assertThatThrownBy(() -> checkGender(Gender.OTHER, "FEMALE"))
                .isInstanceOf(LeavePolicyService.PolicyViolation.class)
                .hasMessageContaining("admissible to female staff only");
    }

    @Test
    void transgender_isTreatedLikeOther_forMaleRestrictedLeave() {
        assertThatThrownBy(() -> checkGender(Gender.TRANSGENDER, "MALE")).isInstanceOf(LeavePolicyService.PolicyViolation.class);
        assertThatThrownBy(() -> checkGender(Gender.OTHER, "MALE")).isInstanceOf(LeavePolicyService.PolicyViolation.class);
    }

    @Test
    void transgenderAndOther_areEligibleForUnrestrictedLeave_likeEveryone() {
        assertThatCode(() -> checkGender(Gender.TRANSGENDER, null)).doesNotThrowAnyException();
        assertThatCode(() -> checkGender(Gender.OTHER, null)).doesNotThrowAnyException();
    }

    @Test
    void maleAndFemale_behaveExactlyAsBefore() {
        assertThatCode(() -> checkGender(Gender.FEMALE, "FEMALE")).doesNotThrowAnyException();
        assertThatCode(() -> checkGender(Gender.MALE, "MALE")).doesNotThrowAnyException();
        assertThatThrownBy(() -> checkGender(Gender.MALE, "FEMALE")).isInstanceOf(LeavePolicyService.PolicyViolation.class);
        assertThatThrownBy(() -> checkGender(Gender.FEMALE, "MALE")).isInstanceOf(LeavePolicyService.PolicyViolation.class);
    }

    @Test
    void theOutcomeForTransgenderIsIdenticalToOtherForEveryRequirement() {
        for (String required : new String[] {null, "MALE", "FEMALE"}) {
            boolean transgenderOk = passes(Gender.TRANSGENDER, required);
            assertThat(transgenderOk).as("requirement " + required).isEqualTo(passes(Gender.OTHER, required));
        }
    }

    private boolean passes(Gender gender, String required) {
        try {
            checkGender(gender, required);
            return true;
        } catch (LeavePolicyService.PolicyViolation e) {
            return false;
        }
    }
}
