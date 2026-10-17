package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.DisabilityBand;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeSocialProfile;
import in.gov.jci.hrms.entity.SocialCategory;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.EmployeeSocialProfileRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Double TA: the eligibility flag and validation guard only - derived server-side from the disability band, fails closed. */
@ExtendWith(MockitoExtension.class)
class DoubleTaEligibilityServiceTest {

    @Mock private EmployeeSocialProfileRepository repository;
    private DoubleTaEligibilityService service;

    @BeforeEach
    void setUp() {
        service = new DoubleTaEligibilityService(repository);
    }

    private EmployeeSocialProfile profile(boolean pwbd, DisabilityBand band, String percentage) {
        EmployeeSocialProfile p = new EmployeeSocialProfile(mock(Employee.class), SocialCategory.GEN);
        p.setPwbd(pwbd);
        p.setDisabilityBand(band);
        if (percentage != null) p.setDisabilityPercentage(new BigDecimal(percentage));
        return p;
    }

    @Test
    void atLeast40_isEligible_andPassesTheGuard() {
        when(repository.findByEmployeeId(1L)).thenReturn(Optional.of(profile(true, DisabilityBand.AT_LEAST_40, null)));

        assertThat(service.isEligible(1L)).isTrue();
        assertThatCode(() -> service.assertEligible(1L)).doesNotThrowAnyException();
    }

    @Test
    void below40_isNotEligible_andTheGuardRejectsAnyDoubleTaAttempt() {
        when(repository.findByEmployeeId(2L)).thenReturn(Optional.of(profile(true, DisabilityBand.BELOW_40, null)));

        assertThat(service.isEligible(2L)).isFalse();
        assertThatThrownBy(() -> service.assertEligible(2L))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessage("Double TA is not permitted: the recorded disability percentage band is below 40%.");
    }

    @Test
    void noSocialProfile_orNoDisabilityDeclared_isNotEligible() {
        when(repository.findByEmployeeId(3L)).thenReturn(Optional.empty());
        when(repository.findByEmployeeId(4L)).thenReturn(Optional.of(profile(false, DisabilityBand.AT_LEAST_40, "80")));

        assertThat(service.isEligible(3L)).isFalse();
        assertThat(service.isEligible(4L)).isFalse();
        assertThatThrownBy(() -> service.assertEligible(3L)).hasMessageContaining("no disability is declared");
        assertThatThrownBy(() -> service.assertEligible(4L)).hasMessageContaining("no disability is declared");
    }

    @Test
    void declaredButNoBandOrPercentage_failsClosed() {
        when(repository.findByEmployeeId(5L)).thenReturn(Optional.of(profile(true, null, null)));

        assertThat(service.isEligible(5L)).isFalse();
        assertThatThrownBy(() -> service.assertEligible(5L)).hasMessageContaining("no disability percentage band is recorded");
    }

    @Test
    void legacyRecordWithOnlyACertifiedPercentage_usesTheDerivedBand() {
        when(repository.findByEmployeeId(6L)).thenReturn(Optional.of(profile(true, null, "40")));
        when(repository.findByEmployeeId(7L)).thenReturn(Optional.of(profile(true, null, "39")));
        when(repository.findByEmployeeId(8L)).thenReturn(Optional.of(profile(true, null, "100")));
        when(repository.findByEmployeeId(9L)).thenReturn(Optional.of(profile(true, null, "1")));
        when(repository.findByEmployeeId(10L)).thenReturn(Optional.of(profile(true, null, "0")));

        assertThat(service.isEligible(6L)).isTrue();
        assertThat(service.isEligible(7L)).isFalse();
        assertThat(service.isEligible(8L)).isTrue();
        assertThat(service.isEligible(9L)).isFalse();
        assertThat(service.isEligible(10L)).isFalse();
    }
}
