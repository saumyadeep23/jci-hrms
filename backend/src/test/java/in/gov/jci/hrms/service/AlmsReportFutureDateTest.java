package in.gov.jci.hrms.service;

import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class AlmsReportFutureDateTest {
    private final AlmsReportService reports = new AlmsReportService(mock(JdbcTemplate.class));
    private final LocalDate tomorrow = LocalDate.now(ZoneId.of("Asia/Kolkata")).plusDays(1);

    @Test
    void attendanceFacingReportsRejectFutureDatesBeforeReadingData() {
        assertThatThrownBy(() -> reports.generateAttendanceHistory(tomorrow, tomorrow, null, null, PageRequest.of(0, 10)))
                .isInstanceOf(BusinessRuleViolationException.class).hasMessageContaining("available only through");
        assertThatThrownBy(() -> reports.generateMusterRoll(tomorrow, tomorrow, null, null, PageRequest.of(0, 10)))
                .isInstanceOf(BusinessRuleViolationException.class).hasMessageContaining("available only through");
        assertThatThrownBy(() -> reports.generatePayrollFeed(tomorrow, tomorrow, null))
                .isInstanceOf(BusinessRuleViolationException.class).hasMessageContaining("available only through");
        assertThatThrownBy(() -> reports.generateEncashmentRegister(tomorrow, tomorrow))
                .isInstanceOf(BusinessRuleViolationException.class).hasMessageContaining("available only through");
    }
}
