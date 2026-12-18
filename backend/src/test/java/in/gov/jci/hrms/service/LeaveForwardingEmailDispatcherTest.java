package in.gov.jci.hrms.service;

import java.sql.ResultSet;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class LeaveForwardingEmailDispatcherTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final EmailService email = mock(EmailService.class);
    private final LeaveForwardingEmailDispatcher dispatcher = new LeaveForwardingEmailDispatcher(jdbc, email);

    @BeforeEach void queuedMessage() throws Exception {
        var rs = mock(ResultSet.class);
        when(rs.getLong("id")).thenReturn(7L);
        when(rs.getString("recipient")).thenReturn("officer@example.com");
        when(rs.getString("subject")).thenReturn("Forwarded leave");
        when(rs.getString("body")).thenReturn("<p>Review leave</p>");
        doAnswer(inv -> List.of(((RowMapper<?>) inv.getArgument(1)).mapRow(rs, 0)))
                .when(jdbc).query(anyString(), any(RowMapper.class));
    }

    @Test void successfulDeliveryMarksSent() {
        dispatcher.dispatch();
        verify(email).send("officer@example.com", "Forwarded leave", "<p>Review leave</p>");
        verify(jdbc).update(contains("status = 'SENT'"), eq(7L));
        verify(jdbc, never()).update(contains("INTERVAL '5 minutes'"), anyLong());
    }

    @Test void failureSchedulesRetryWithoutMarkingSent() {
        doThrow(new IllegalStateException("SMTP unavailable")).when(email).send(anyString(), anyString(), anyString());
        dispatcher.dispatch();
        verify(jdbc).update(contains("WHEN attempts + 1 >= 5 THEN 'FAILED'"), eq(7L));
        verify(jdbc, never()).update(contains("status = 'SENT'"), anyLong());
    }
}
