package in.gov.jci.hrms.entity;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The option values added by V146, and the legacy values that must keep working. */
class EmployeeOptionEnumsTest {

    @Test
    void gender_hasTransgender_andEveryExistingValueIsPreserved() {
        assertThat(Gender.valueOf("TRANSGENDER")).isEqualTo(Gender.TRANSGENDER);
        assertThat(Gender.values()).contains(Gender.MALE, Gender.FEMALE, Gender.OTHER, Gender.PREFER_NOT_TO_SAY, Gender.TRANSGENDER);
    }

    @Test
    void maritalStatus_hasLegallySeparated_andEveryExistingValueIsPreserved() {
        assertThat(MaritalStatus.valueOf("LEGALLY_SEPARATED")).isEqualTo(MaritalStatus.LEGALLY_SEPARATED);
        assertThat(MaritalStatus.values()).contains(MaritalStatus.SINGLE, MaritalStatus.MARRIED, MaritalStatus.WIDOWED, MaritalStatus.DIVORCED, MaritalStatus.OTHER);
    }

    @Test
    void bloodGroup_hasNoUnknownValue_unknownHistoricalRecordsAreSimplyNull() {
        assertThatThrownBy(() -> BloodGroup.valueOf("UNKNOWN")).isInstanceOf(IllegalArgumentException.class);
        assertThat(BloodGroup.values()).hasSize(8);
    }

    @Test
    void qualificationLevel_caCmaCs_roundTripsThroughItsConverter_andExistingValuesStillDo() {
        QualificationLevelConverter converter = new QualificationLevelConverter();

        assertThat(converter.convertToDatabaseColumn(QualificationLevel.CA_CMA_CS)).isEqualTo("CA_CMA_CS");
        assertThat(converter.convertToEntityAttribute("CA_CMA_CS")).isEqualTo(QualificationLevel.CA_CMA_CS);
        for (QualificationLevel level : QualificationLevel.values()) {
            assertThat(converter.convertToEntityAttribute(converter.convertToDatabaseColumn(level))).isEqualTo(level);
        }
        assertThat(converter.convertToDatabaseColumn(QualificationLevel.TENTH_SECONDARY)).isEqualTo("10TH_SECONDARY");
    }

    @Test
    void courseType_hasPrivate_andExistingValuesArePreserved() {
        assertThat(CourseType.valueOf("PRIVATE")).isEqualTo(CourseType.PRIVATE);
        assertThat(CourseType.values()).contains(CourseType.FULL_TIME, CourseType.PART_TIME, CourseType.DISTANCE_CORRESPONDENCE, CourseType.ONLINE);
    }

    @Test
    void divisionClass_hasNoFcdValue_itNeverExistedAndHistoricalValuesAreUntouched() {
        assertThatThrownBy(() -> DivisionClass.valueOf("FCD")).isInstanceOf(IllegalArgumentException.class);
        assertThat(DivisionClass.values()).containsExactly(DivisionClass.DISTINCTION, DivisionClass.FIRST_CLASS, DivisionClass.SECOND_CLASS,
                DivisionClass.PASS_CLASS, DivisionClass.GRADE_A, DivisionClass.GRADE_B, DivisionClass.GRADE_C);
    }

    @Test
    void pastServiceOrganizationType_hasPsbAndPsi_andExistingValuesArePreserved() {
        assertThat(PastServiceOrganizationType.valueOf("PSB")).isEqualTo(PastServiceOrganizationType.PSB);
        assertThat(PastServiceOrganizationType.valueOf("PSI")).isEqualTo(PastServiceOrganizationType.PSI);
        assertThat(PastServiceOrganizationType.values()).contains(PastServiceOrganizationType.CENTRAL_GOVT, PastServiceOrganizationType.STATE_GOVT,
                PastServiceOrganizationType.CENTRAL_PSU, PastServiceOrganizationType.STATE_PSU, PastServiceOrganizationType.AUTONOMOUS_BODY,
                PastServiceOrganizationType.DEFENCE_ARMY_NAVY_AIRFORCE, PastServiceOrganizationType.PRIVATE_SECTOR, PastServiceOrganizationType.OTHER);
    }

    @Test
    void recruitmentMode_keepsPromotionInTheEnumSoHistoricalRecordsStillLoad() {
        assertThat(RecruitmentMode.valueOf("PROMOTION")).isEqualTo(RecruitmentMode.PROMOTION);
    }
}
