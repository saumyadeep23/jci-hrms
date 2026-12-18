package in.gov.jci.hrms.service;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import java.time.LocalDate;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class BasOfficialDutyServiceTest {
    final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    final AttendanceDayLock dayLock = mock(AttendanceDayLock.class);
    final BasOfficialDutyService service = new BasOfficialDutyService(jdbc, dayLock);
    final LocalDate date = LocalDate.of(2026, 11, 26);

    @Test void requiresIdentifiedOfficerAndRemarksBeforeAccessingDatabase() {
        assertThatThrownBy(() -> service.validateAndDescribe(1L, date, null, "Verified", "Order 123")).hasMessageContaining("identified HR");
        assertThatThrownBy(() -> service.validateAndDescribe(1L, date, 2L, " ", "Order 123")).hasMessageContaining("Remarks are required");
        verifyNoInteractions(jdbc, dayLock);
    }
    @Test void acceptsOmittedOrBlankOrderReferenceFromOlderScreens() {
        assertThat(service.validateAndDescribe(1L, date, 2L, "On tour to Siliguri & Malda", null))
                .isEqualTo("Approval/order reference: Not provided\nHR remarks: On tour to Siliguri & Malda");
        assertThat(service.validateAndDescribe(1L, date, 2L, "Verified", "  "))
                .endsWith("HR remarks: Verified");
    }
    @Test void rejectsOversizedEvidenceAndFutureDates() {
        assertThatThrownBy(() -> service.validateAndDescribe(1L, date, 2L, "Verified", "x".repeat(201))).hasMessageContaining("200 characters");
        assertThatThrownBy(() -> service.validateAndDescribe(1L, LocalDate.now().plusDays(3), 2L, "Verified", "Order 123")).hasMessageContaining("future date");
        assertThatThrownBy(() -> service.validateAndDescribe(1L, date, 2L, "x".repeat(251), "Order 123")).hasMessageContaining("250 characters");
        verifyNoInteractions(jdbc, dayLock);
    }
    @Test void recordsTrimmedEvidenceAndLocksTheDay() {
        assertThat(service.validateAndDescribe(1L, date, 2L, " Verified ", " Order 123 "))
                .isEqualTo("Approval/order reference: Order 123\nHR remarks: Verified");
        verify(dayLock).lock(1L, date);
    }
    @Test void maximumEvidenceFitsExistingLedgerColumn() {
        assertThat(service.validateAndDescribe(1L, date, 2L, "r".repeat(250), "o".repeat(200)).length()).isLessThanOrEqualTo(500);
    }
    @Test void blocksFinalisedPeriod() {
        when(jdbc.queryForObject(contains("attendance_period_finalisations"), eq(Boolean.class), any(), any())).thenReturn(true);
        assertThatThrownBy(() -> service.validateAndDescribe(1L, date, 2L, "Verified", "Order 123")).hasMessageContaining("finalised attendance period");
    }
    @Test void blocksFinalisedDayEvenWithoutActivePeriod() {
        when(jdbc.queryForObject(contains("daily_attendance"), eq(Boolean.class), any(), any())).thenReturn(true);
        assertThatThrownBy(() -> service.validateAndDescribe(1L, date, 2L, "Verified", "Order 123")).hasMessageContaining("finalised attendance");
    }
}
