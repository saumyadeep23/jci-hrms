package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.entity.LeaveApplication;
import in.gov.jci.hrms.entity.LeaveApplicationStatus;
import in.gov.jci.hrms.entity.LeaveType;
import in.gov.jci.hrms.repository.LeaveApplicationRepository;
import in.gov.jci.hrms.repository.StationLeaveRequestRepository;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class LeaveDraftHistoryTest {
    @Test
    void ownRhDraftCanBeFoundAndFilteredInHistory() {
        var leaves = mock(LeaveApplicationRepository.class);
        var stations = mock(StationLeaveRequestRepository.class);
        var controller = new LeaveApplicationController(null, null, leaves, stations);
        var draft = mock(LeaveApplication.class);
        var type = mock(LeaveType.class);
        when(type.getCode()).thenReturn("RH");
        when(draft.getId()).thenReturn(151L);
        when(draft.getLeaveType()).thenReturn(type);
        when(draft.getStatus()).thenReturn(LeaveApplicationStatus.DRAFT);
        when(draft.getStartDate()).thenReturn(LocalDate.of(2026, 11, 9));
        when(draft.getEndDate()).thenReturn(LocalDate.of(2026, 11, 9));
        when(draft.getCreatedAt()).thenReturn(Instant.parse("2026-11-02T09:10:21Z"));
        var cancelled = mock(LeaveApplication.class);
        when(cancelled.getStatus()).thenReturn(LeaveApplicationStatus.CANCELLED);
        when(leaves.findByEmployeeId(2796L)).thenReturn(List.of(draft, cancelled));
        when(stations.findByEmployeeIdOrderByDepartureAtDesc(2796L)).thenReturn(List.of());
        var auth = new JwtAuthenticationToken(Jwt.withTokenValue("test").header("alg", "none")
                .subject("employee").claim("employee_id", 2796L).build());

        var result = controller.mine(2026, "RH", "DRAFT", 0, 20, auth);

        assertEquals(1, result.total());
        assertEquals("LV-151", result.items().getFirst().applicationNumber());
        assertEquals("DRAFT", result.items().getFirst().status());
        assertTrue(result.items().getFirst().cancellable());
        verify(leaves).findByEmployeeId(2796L);
        assertEquals(0, controller.mine(2026, "RH", "APPROVED", 0, 20, auth).total());
    }
}
