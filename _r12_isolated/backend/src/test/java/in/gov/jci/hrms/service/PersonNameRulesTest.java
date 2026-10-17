package in.gov.jci.hrms.service;

import in.gov.jci.hrms.exception.FieldErrorDetail;
import in.gov.jci.hrms.exception.FieldValidationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Name rule: first mandatory, middle/last optional, Unicode letters with single internal spaces, trimmed; edit checks only changed parts. */
class PersonNameRulesTest {

    // ---------------------------------------------------------------- normalisation

    @Test
    void normalise_trimsAndCollapsesInternalWhitespace_blankBecomesNull() {
        assertThat(PersonNameRules.normalise("  Saumyadeep  ")).isEqualTo("Saumyadeep");
        assertThat(PersonNameRules.normalise("Kumar    Rao")).isEqualTo("Kumar Rao");
        assertThat(PersonNameRules.normalise("Kumar\t Rao\n")).isEqualTo("Kumar Rao");
        assertThat(PersonNameRules.normalise("   ")).isNull();
        assertThat(PersonNameRules.normalise("")).isNull();
        assertThat(PersonNameRules.normalise(null)).isNull();
    }

    // ---------------------------------------------------------------- the letters-only rule

    @ParameterizedTest
    @ValueSource(strings = {"Saumyadeep", "Kumar Rao", "Ghosh", "José", "Élise", "Müller", "Ñandú", "अनिल", "সৌম্যদীপ", "தமிழ்", "Ann Marie Louise"})
    void validParts(String name) {
        assertThat(PersonNameRules.isValidPart(name)).as(name).isTrue();
        assertThatCode(() -> PersonNameRules.assertValidForCreate(name, name, name)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = {"Ravi2", "2Ravi", "123", "Anne-Marie", "M.", "M. Rahman", "O'Brien", "O’Brien", "Rao_", "Ra@vi", "Rao!", "Rao/Sen", "Rao (Jr)", "R Rao​"})
    void invalidParts_digitsHyphenDotApostropheAndOtherSymbolsAreRejected(String name) {
        assertThat(PersonNameRules.isValidPart(PersonNameRules.normalise(name))).as(name).isFalse();
        assertThatThrownBy(() -> PersonNameRules.assertValidForCreate("Valid", name, "Valid"))
                .isInstanceOf(FieldValidationException.class)
                .satisfies(e -> assertThat(((FieldValidationException) e).getFieldErrors())
                        .extracting(FieldErrorDetail::field).containsExactly("middleName"));
    }

    @Test
    void errorMessagesAreFieldLevelAndClear() {
        List<FieldErrorDetail> errors = PersonNameRules.errorsForCreate("personal.", "Ravi1", "Anne-Marie", "O'Brien");

        assertThat(errors).extracting(FieldErrorDetail::field).containsExactly("personal.firstName", "personal.middleName", "personal.lastName");
        assertThat(errors.get(0).message()).isEqualTo("First name may contain letters and single spaces only (no digits, hyphens, dots, apostrophes or other symbols).");
        assertThat(errors.get(1).message()).startsWith("Middle name may contain letters");
        assertThat(errors.get(2).message()).startsWith("Last name may contain letters");
    }

    // ---------------------------------------------------------------- mandatory / optional

    @Test
    void firstNameIsMandatory_middleAndLastAreNot() {
        assertThatThrownBy(() -> PersonNameRules.assertValidForCreate("   ", null, null))
                .isInstanceOf(FieldValidationException.class)
                .hasMessageContaining("firstName: First name is required.");
        assertThatThrownBy(() -> PersonNameRules.assertValidForCreate(null, "Kumar", "Rao"))
                .isInstanceOf(FieldValidationException.class);

        assertThatCode(() -> PersonNameRules.assertValidForCreate("Saumyadeep", null, null)).doesNotThrowAnyException();
        assertThatCode(() -> PersonNameRules.assertValidForCreate("Saumyadeep", "", "  ")).doesNotThrowAnyException();
        assertThatCode(() -> PersonNameRules.assertValidForCreate("Saumyadeep", "Kumar", null)).doesNotThrowAnyException();
    }

    @Test
    void surroundingWhitespaceIsTrimmedBeforeValidation() {
        assertThatCode(() -> PersonNameRules.assertValidForCreate("  Saumyadeep ", "  Kumar   Rao ", " Ghosh  ")).doesNotThrowAnyException();
    }

    // ---------------------------------------------------------------- edit: only changed parts are held to the rule

    @Test
    void edit_unchangedLegacyNamePartsNeverBlockAnUnrelatedEdit() {
        // stored legacy values that break the rule
        assertThatCode(() -> PersonNameRules.assertValidForUpdate("MD. ABDUL", "Sk.", "RAHMAN-2", "MD. ABDUL", "Sk.", "RAHMAN-2"))
                .doesNotThrowAnyException();
        // unchanged after normalisation (extra spaces only) is still "unchanged"
        assertThatCode(() -> PersonNameRules.assertValidForUpdate("  MD. ABDUL ", null, "RAHMAN-2", "MD. ABDUL", null, "RAHMAN-2"))
                .doesNotThrowAnyException();
    }

    @Test
    void edit_aChangedPartIsCheckedStrictly_andOnlyThatPart() {
        assertThatThrownBy(() -> PersonNameRules.assertValidForUpdate("MD. ABDUL", null, "Rahman-Sen", "MD. ABDUL", null, "RAHMAN-2"))
                .isInstanceOf(FieldValidationException.class)
                .satisfies(e -> assertThat(((FieldValidationException) e).getFieldErrors())
                        .extracting(FieldErrorDetail::field).containsExactly("lastName")); // firstName is legacy-but-unchanged: not re-checked

        // fixing the legacy part to a valid value is accepted
        assertThatCode(() -> PersonNameRules.assertValidForUpdate("Abdul", null, "RAHMAN-2", "MD. ABDUL", null, "RAHMAN-2"))
                .doesNotThrowAnyException();
    }

    @Test
    void edit_blankingOptionalPartsIsAllowed_blankingFirstNameIsNot() {
        assertThatCode(() -> PersonNameRules.assertValidForUpdate("Saumyadeep", "", "", "Saumyadeep", "Kumar", "Ghosh")).doesNotThrowAnyException();
        assertThatThrownBy(() -> PersonNameRules.assertValidForUpdate("", "Kumar", "Ghosh", "Saumyadeep", "Kumar", "Ghosh"))
                .isInstanceOf(FieldValidationException.class)
                .hasMessageContaining("First name is required.");
    }

    @Test
    void edit_addingANewInvalidMiddleNameToALegacyRecordIsRejected() {
        assertThatThrownBy(() -> PersonNameRules.assertValidForUpdate("MD. ABDUL", "K2", null, "MD. ABDUL", null, null))
                .isInstanceOf(FieldValidationException.class)
                .satisfies(e -> assertThat(((FieldValidationException) e).getFieldErrors())
                        .extracting(FieldErrorDetail::field).containsExactly("middleName"));
    }
}
