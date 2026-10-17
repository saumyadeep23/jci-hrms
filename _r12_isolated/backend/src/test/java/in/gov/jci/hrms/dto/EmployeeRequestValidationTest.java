package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.EmployeeStatus;
import in.gov.jci.hrms.entity.Gender;
import in.gov.jci.hrms.entity.MaritalStatus;
import in.gov.jci.hrms.entity.Salutation;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * PIMS Personal Particulars enhancement (V126) - Bean Validation coverage for
 * EmployeeRequest's Height (H04/H05) and Personal Mark of Identification
 * (PM04) constraints. Plain jakarta.validation Validator, no Spring context -
 * fast, no DB. Defense-in-depth at the database level (the
 * ck_employees_height_* CHECK constraints, which a caller bypassing the
 * controller/DTO layer would still hit) is separately verified by
 * CleanDatabaseBootstrapIT's V125-&gt;V126 upgrade test.
 */
class EmployeeRequestValidationTest {

    private static ValidatorFactory factory;
    private static Validator validator;

    @BeforeAll
    static void setUpValidator() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void closeValidator() {
        factory.close();
    }

    private EmployeeRequest baseRequest(Integer heightFeet, Integer heightInches, String personalMark) {
        return new EmployeeRequest(
                Salutation.MR, "Test", null, "Employee", Gender.MALE, LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE,
                null, "Indian", null, "ABCDE1234F", null, null, null, "test@example.com", null, "9000000000", null,
                LocalDate.of(2024, 1, 1), 1L, 1L, null, null, null, EmployeeStatus.ACTIVE, false, null, null, null, null, null,
                null, heightFeet, heightInches, null, null, personalMark);
    }

    private boolean violatesProperty(Set<ConstraintViolation<EmployeeRequest>> violations, String property) {
        return violations.stream().anyMatch(v -> v.getPropertyPath().toString().equals(property));
    }

    @Test void h04_inchesTwelve_rejected() {
        assertThat(violatesProperty(validator.validate(baseRequest(5, 12, null)), "heightInches")).isTrue();
    }

    @Test void h05_negativeInches_rejected() {
        assertThat(violatesProperty(validator.validate(baseRequest(5, -1, null)), "heightInches")).isTrue();
    }

    @Test void h05_negativeFeet_rejected() {
        assertThat(violatesProperty(validator.validate(baseRequest(-1, 5, null)), "heightFeet")).isTrue();
    }

    @Test void height_withinRange_accepted() {
        Set<ConstraintViolation<EmployeeRequest>> violations = validator.validate(baseRequest(5, 11, null));
        assertThat(violatesProperty(violations, "heightFeet")).isFalse();
        assertThat(violatesProperty(violations, "heightInches")).isFalse();
    }

    @Test void pm04_maximumLength_enforced() {
        assertThat(violatesProperty(validator.validate(baseRequest(null, null, "x".repeat(256))), "personalMarkOfIdentification")).isTrue();
    }

    @Test void pm04_atMaximumLength_accepted() {
        assertThat(violatesProperty(validator.validate(baseRequest(null, null, "x".repeat(255))), "personalMarkOfIdentification")).isFalse();
    }
}
