package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.CombinedLeaveApplicationRequest;
import in.gov.jci.hrms.dto.StandaloneRhApplicationRequest;
import in.gov.jci.hrms.dto.StationLeaveRequestDto;
import in.gov.jci.hrms.entity.LeaveSession;
import in.gov.jci.hrms.service.CombinedLeaveApplicationService;
import in.gov.jci.hrms.service.StandaloneRhApplicationService;
import in.gov.jci.hrms.service.StationLeaveService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.time.Instant;
import java.time.LocalDate;

import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class RhSelfServiceOwnershipTest {
    @Mock StandaloneRhApplicationService rhService;
    @Mock CombinedLeaveApplicationService combinedService;
    @Mock StationLeaveService stationLeaveService;

    @Test
    void controllersDeriveEmployeeEightFromAuthenticatedPrincipal_notRequestPayload() {
        JwtAuthenticationToken authentication = authentication(8L);
        StandaloneRhApplicationRequest rh = new StandaloneRhApplicationRequest(3L, "Observance",
                false, null, null, null, null);
        new StandaloneRhApplicationController(rhService).create(rh, authentication);
        verify(rhService).create(rh, 8L);

        CombinedLeaveApplicationRequest combined = new CombinedLeaveApplicationRequest(10L,
                LocalDate.of(2026, 10, 19), LocalDate.of(2026, 10, 19), LeaveSession.FULL_DAY,
                11L, LocalDate.of(2026, 10, 20), LeaveSession.FULL_DAY, 3L, "Observance",
                false, null, null, null, null);
        new CombinedLeaveController(combinedService).create(combined, authentication);
        verify(combinedService).create(combined, 8L);
        new CombinedLeaveController(combinedService).rhDate(LocalDate.of(2026, 11, 6), false, authentication);
        verify(combinedService).rhDate(8L, LocalDate.of(2026, 11, 6), false);

        StationLeaveRequestDto station = new StationLeaveRequestDto(Instant.parse("2026-10-19T12:00:00Z"),
                Instant.parse("2026-10-21T12:00:00Z"), "Delhi", "9999999999", "Travel");
        new StationLeaveController(stationLeaveService).create(station, authentication);
        verify(stationLeaveService).create(station, 8L);
    }

    private JwtAuthenticationToken authentication(Long employeeId) {
        Instant now = Instant.parse("2026-09-18T00:00:00Z");
        Jwt jwt = Jwt.withTokenValue("test-token").header("alg", "none").subject("employee")
                .claim("employee_id", employeeId).issuedAt(now).expiresAt(now.plusSeconds(3600)).build();
        return new JwtAuthenticationToken(jwt);
    }
}
