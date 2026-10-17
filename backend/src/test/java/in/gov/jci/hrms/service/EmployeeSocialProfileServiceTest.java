package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.SocialProfileRequest;
import in.gov.jci.hrms.dto.SocialProfileResponse;
import in.gov.jci.hrms.entity.DisabilityBand;
import in.gov.jci.hrms.entity.DisabilityTypeMaster;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeSocialProfile;
import in.gov.jci.hrms.entity.SocialCategory;
import in.gov.jci.hrms.exception.FieldValidationException;
import in.gov.jci.hrms.repository.DisabilityTypeMasterRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.EmployeeSocialProfileRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * HR / Edit Employee write path (shared Disability rules) and the unchanged self-service change-request path, which now
 * derives the two-value band server-side from the certified percentage it carries.
 */
@ExtendWith(MockitoExtension.class)
class EmployeeSocialProfileServiceTest {

    private static final long EMPLOYEE_ID = 8L;
    private static final String UDID = "AB1234567890123456";

    @Mock private EmployeeSocialProfileRepository socialProfileRepository;
    @Mock private EmployeeRepository employeeRepository;
    @Mock private DisabilityTypeMasterRepository disabilityTypeMasterRepository;

    private EmployeeSocialProfileService service;
    private Employee employee;
    private EmployeeSocialProfile stored;
    private DisabilityTypeMaster hh;
    private DisabilityTypeMaster retiredHearing;

    @BeforeEach
    void setUp() {
        service = new EmployeeSocialProfileService(socialProfileRepository, employeeRepository, disabilityTypeMasterRepository);
        employee = mock(Employee.class);
        lenient().when(employee.getId()).thenReturn(EMPLOYEE_ID);
        lenient().when(employeeRepository.findById(EMPLOYEE_ID)).thenReturn(Optional.of(employee));
        stored = new EmployeeSocialProfile(employee, SocialCategory.GEN);
        lenient().when(socialProfileRepository.findByEmployeeId(EMPLOYEE_ID)).thenReturn(Optional.of(stored));
        lenient().when(socialProfileRepository.saveAndFlush(any(EmployeeSocialProfile.class))).thenAnswer(inv -> inv.getArgument(0));

        hh = new DisabilityTypeMaster("HH", "Hearing Handicapped (HH)", true);
        ReflectionTestUtils.setField(hh, "id", 2L);
        retiredHearing = new DisabilityTypeMaster("HEARING_IMPAIRMENT", "Hearing Impairment", false);
        ReflectionTestUtils.setField(retiredHearing, "id", 9L);
        ReflectionTestUtils.setField(retiredHearing, "supersededByCode", "HH");
        lenient().when(disabilityTypeMasterRepository.findById(2L)).thenReturn(Optional.of(hh));
        lenient().when(disabilityTypeMasterRepository.findById(9L)).thenReturn(Optional.of(retiredHearing));
    }

    private SocialProfileRequest request(boolean pwbd, Long typeId, DisabilityBand band, String udid) {
        return new SocialProfileRequest(SocialCategory.GEN, null, pwbd, null, typeId, null, false, false, band, udid);
    }

    // ---------------------------------------------------------------- HR / Edit Employee

    @Test
    void upsert_storesTypeBandAndNormalisedUdid_andReturnsDerivedDoubleTaEligibility() {
        SocialProfileResponse response = service.upsert(EMPLOYEE_ID, request(true, 2L, DisabilityBand.AT_LEAST_40, "ab1234567890123456"));

        assertThat(response.isPwbd()).isTrue();
        assertThat(response.disabilityTypeCode()).isEqualTo("HH");
        assertThat(response.disabilityBand()).isEqualTo(DisabilityBand.AT_LEAST_40);
        assertThat(response.doubleTaEligible()).isTrue();
        assertThat(response.udid()).isEqualTo(UDID);
        assertThat(response.udidMissing()).isFalse();
        assertThat(response.disabilityTypeActive()).isTrue();
    }

    @Test
    void upsert_belowFortyIsNotDoubleTaEligible() {
        SocialProfileResponse response = service.upsert(EMPLOYEE_ID, request(true, 2L, DisabilityBand.BELOW_40, UDID));

        assertThat(response.disabilityBand()).isEqualTo(DisabilityBand.BELOW_40);
        assertThat(response.doubleTaEligible()).isFalse();
    }

    @Test
    void upsert_neverAcceptsAnArbitraryPercentage_theLegacyValueIsPreservedAsRecorded() {
        stored.setPwbd(true);
        stored.setDisabilityTypeMaster(hh);
        stored.setDisabilityPercentage(new BigDecimal("55"));
        stored.setDisabilityBand(DisabilityBand.AT_LEAST_40);
        stored.setUdid(UDID);

        // a caller still sending the retired free-numeric field: it is ignored
        service.upsert(EMPLOYEE_ID, new SocialProfileRequest(SocialCategory.GEN, null, true, null, 2L, new BigDecimal("12"), false, false, DisabilityBand.AT_LEAST_40, UDID));

        assertThat(stored.getDisabilityPercentage()).isEqualByComparingTo("55");
    }

    @Test
    void upsert_notDeclared_clearsEverythingIncludingBandAndUdid() {
        stored.setPwbd(true);
        stored.setDisabilityTypeMaster(hh);
        stored.setDisabilityBand(DisabilityBand.AT_LEAST_40);
        stored.setUdid(UDID);

        SocialProfileResponse response = service.upsert(EMPLOYEE_ID, request(false, null, null, null));

        assertThat(response.isPwbd()).isFalse();
        assertThat(response.disabilityBand()).isNull();
        assertThat(response.udid()).isNull();
        assertThat(response.doubleTaEligible()).isFalse();
    }

    @Test
    void upsert_declaredWithoutRequiredFields_isRejectedWithFieldErrors() {
        assertThatThrownBy(() -> service.upsert(EMPLOYEE_ID, request(true, null, null, null)))
                .isInstanceOfSatisfying(FieldValidationException.class, e -> assertThat(e.getFieldErrors())
                        .extracting(in.gov.jci.hrms.exception.FieldErrorDetail::field)
                        .containsExactlyInAnyOrder("disabilityTypeId", "disabilityBand", "udid"));
    }

    @Test
    void upsert_udidHeldByAnotherEmployee_isRejected() {
        when(socialProfileRepository.existsByUdidAndEmployeeIdNot(UDID, EMPLOYEE_ID)).thenReturn(true);

        assertThatThrownBy(() -> service.upsert(EMPLOYEE_ID, request(true, 2L, DisabilityBand.BELOW_40, UDID)))
                .isInstanceOf(FieldValidationException.class)
                .hasMessage("udid: This UDID is already recorded for another employee.");
    }

    @Test
    void response_forALegacyRetiredType_showsTheSuggestedMapping_withoutOverwritingIt() {
        stored.setPwbd(true);
        stored.setDisabilityTypeMaster(retiredHearing);
        stored.setDisabilityPercentage(new BigDecimal("55"));

        SocialProfileResponse response = service.getByEmployee(EMPLOYEE_ID);

        assertThat(response.disabilityTypeCode()).isEqualTo("HEARING_IMPAIRMENT");   // preserved
        assertThat(response.disabilityTypeActive()).isFalse();
        assertThat(response.suggestedDisabilityTypeCode()).isEqualTo("HH");
        assertThat(response.disabilityBand()).isEqualTo(DisabilityBand.AT_LEAST_40); // derived from the historical percentage
        assertThat(response.doubleTaEligible()).isTrue();
        assertThat(response.udidMissing()).isTrue();
        assertThat(stored.getDisabilityTypeMaster()).isSameAs(retiredHearing);
    }

    @Test
    void response_ForAnActiveType_hasNoSuggestion_andWithoutUdidStripsTheValue() {
        SocialProfileResponse response = service.upsert(EMPLOYEE_ID, request(true, 2L, DisabilityBand.AT_LEAST_40, UDID));

        assertThat(response.suggestedDisabilityTypeCode()).isNull();
        assertThat(response.withoutUdid().udid()).isNull();
        assertThat(response.withoutUdid().toString()).doesNotContain(UDID);
        assertThat(response.withoutUdid().doubleTaEligible()).isTrue();
    }

    // ---------------------------------------------------------------- self-service change request (process unchanged)

    @Test
    void selfService_derivesTheBandFromTheCertifiedPercentage_atTheBoundaries() {
        for (String[] c : new String[][] {{"0", "BELOW_40"}, {"1", "BELOW_40"}, {"39", "BELOW_40"}, {"40", "AT_LEAST_40"}, {"100", "AT_LEAST_40"}}) {
            SocialProfileResponse response = service.applyDisabilityParticulars(EMPLOYEE_ID, true, 2L, new BigDecimal(c[0]));

            assertThat(response.disabilityBand()).as(c[0] + "%").isEqualTo(DisabilityBand.valueOf(c[1]));
            assertThat(response.doubleTaEligible()).as(c[0] + "%").isEqualTo(c[1].equals("AT_LEAST_40"));
            assertThat(response.disabilityPercentage()).isEqualByComparingTo(c[0]);   // the certified value is recorded as submitted
        }
    }

    @Test
    void selfService_doesNotRequireOrTouchTheUdid() {
        stored.setPwbd(true);
        stored.setUdid(UDID);

        SocialProfileResponse response = service.applyDisabilityParticulars(EMPLOYEE_ID, true, 2L, new BigDecimal("60"));

        assertThat(response.udid()).isEqualTo(UDID);
    }

    @Test
    void selfService_notDeclaredClearsTypeBandAndUdid() {
        stored.setPwbd(true);
        stored.setDisabilityBand(DisabilityBand.AT_LEAST_40);
        stored.setUdid(UDID);
        stored.setDisabilityPercentage(new BigDecimal("60"));

        SocialProfileResponse response = service.applyDisabilityParticulars(EMPLOYEE_ID, false, null, null);

        assertThat(response.isPwbd()).isFalse();
        assertThat(response.disabilityBand()).isNull();
        assertThat(response.udid()).isNull();
        assertThat(response.disabilityPercentage()).isNull();
    }
}
