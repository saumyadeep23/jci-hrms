package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.MobilePunchRequest;
import in.gov.jci.hrms.entity.PunchType;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.MobilePunchRepository;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class MobilePunchServiceBiometricBypassTest {

    @Test
    void browserFacialEvidence_isRejectedBeforeTheGeneralPunchPipeline() {
        MobilePunchService service = new MobilePunchService(
                mock(MobilePunchRepository.class), mock(PunchSubmissionService.class), mock(AttendancePolicyService.class));
        MobilePunchRequest request = new MobilePunchRequest(1L, Instant.parse("2026-10-17T09:00:00Z"), PunchType.IN,
                new BigDecimal("22.5726"), new BigDecimal("88.3639"), new BigDecimal("5"), "browser-device",
                "photos/web_cam_punch.jpg");

        assertThatThrownBy(() -> service.create(request, 1L, false))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageStartingWith("BIOMETRIC_PUNCH_REQUIRES_SECURE_MOBILE_APP");
    }
}
