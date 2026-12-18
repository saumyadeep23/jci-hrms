package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.security.auth.ApplicationUrlBuilder;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class LeaveForwardingNotificationServiceTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final ApplicationUrlBuilder urls = mock(ApplicationUrlBuilder.class);
    private final LeaveForwardingNotificationService service = new LeaveForwardingNotificationService(jdbc, urls);

    private LeaveApplication segment(long id, Employee recipient) {
        var application = mock(LeaveApplication.class);
        var employee = mock(Employee.class);
        var type = mock(LeaveType.class);
        when(employee.displayName()).thenReturn("Applicant <script>");
        when(employee.getEmployeeCode()).thenReturn("3000");
        when(type.getName()).thenReturn("Casual Leave");
        when(application.getId()).thenReturn(id);
        when(application.getEmployee()).thenReturn(employee);
        when(application.getCurrentAssignedTo()).thenReturn(recipient);
        when(application.getLeaveType()).thenReturn(type);
        when(application.getStartDate()).thenReturn(LocalDate.of(2026, 12, 4));
        when(application.getEndDate()).thenReturn(LocalDate.of(2026, 12, 5));
        when(application.getTotalDays()).thenReturn(new BigDecimal("2.0"));
        when(application.getLeaveSession()).thenReturn(LeaveSession.FULL_DAY);
        when(urls.leaveForwardingUrl()).thenReturn("https://hrms.example/leave-approvals");
        return application;
    }

    @Test void combinedForwardProducesOneEmailContainingBothSegmentsAndEscapesContent() {
        var recipient = mock(Employee.class);
        when(recipient.getOfficialEmail()).thenReturn(" officer@jci.example ");
        when(recipient.displayName()).thenReturn("Officer");
        var actor = mock(Employee.class);
        when(actor.displayName()).thenReturn("Forwarding Officer");
        service.enqueue(List.of(segment(12, recipient), segment(13, recipient)), actor, "Reviewed <b>\nPlease act");
        verify(jdbc, times(1)).update(anyString(), eq(12L), eq("officer@jci.example"),
                contains("LV-12"), argThat((String body) -> body.contains("LV-13")
                        && body.contains("04-12-2026") && body.contains("05-12-2026")
                        && body.contains("Applicant &lt;script&gt;") && !body.contains("<script>")
                        && body.contains("Reviewed &lt;b&gt;<br>Please act")
                        && body.contains("Forwarding Officer")
                        && body.contains("https://hrms.example/leave-approvals")), eq("PENDING"));
    }

    @Test void usesPersonalAddressOnlyWhenOfficialAddressIsMissing() {
        var recipient = mock(Employee.class);
        when(recipient.getOfficialEmail()).thenReturn(" ");
        when(recipient.getPersonalEmail()).thenReturn("personal@example.com");
        service.enqueue(List.of(segment(12, recipient)), mock(Employee.class), null);
        verify(jdbc).update(anyString(), eq(12L), eq("personal@example.com"), anyString(),
                contains("No remarks recorded."), eq("PENDING"));
    }

    @Test void missingAddressIsRecordedRatherThanPretendingDeliverySucceeded() {
        service.enqueue(List.of(segment(12, mock(Employee.class))), mock(Employee.class), null);
        verify(jdbc).update(anyString(), eq(12L), isNull(), anyString(), anyString(), eq("NO_ADDRESS"));
    }

    @Test void noLeaveReasonOrMedicalDetailsAreIncluded() {
        var a = segment(12, mock(Employee.class));
        when(a.getReason()).thenReturn("private medical details");
        String body = LeaveForwardingNotificationService.body(List.of(a), mock(Employee.class), null, "https://hrms.example");
        assertThat(body).doesNotContain("private medical details").contains("remains pending");
    }

    @Test void suppressedMailLeavesQueueUntouched() {
        new LeaveForwardingEmailDispatcher(jdbc, mock(LoggingEmailService.class)).dispatch();
        verifyNoInteractions(jdbc);
    }
}
