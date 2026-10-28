package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.EmployeeRepository;
import org.junit.jupiter.api.Test;
import java.time.*;
import java.util.List;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.assertj.core.api.Assertions.*;

class BirthdayWallServiceTest {
    private final EmployeeRepository repository = mock(EmployeeRepository.class);
    private Employee employee(String name, LocalDate dob) {
        Employee employee = new Employee("E-1", name, "Kumar", "test@example.com", LocalDate.of(2020,1,1), new Department("HR", "Human Resources"), new Designation("Officer"));
        employee.setDateOfBirth(dob);
        return employee;
    }
    @Test void groupsTodayAndUpcomingAndHandlesYearEndWithAlphabeticalTies() {
        when(repository.findBirthdayWallEmployees(anyCollection(), anyCollection())).thenReturn(List.of(
                employee("Zoya", LocalDate.of(1990,12,30)), employee("Asha", LocalDate.of(1988,12,30)),
                employee("Bina", LocalDate.of(1992,1,5)), employee("Outside", LocalDate.of(1992,1,6))));
        var result = new BirthdayWallService(repository, Clock.fixed(Instant.parse("2026-12-29T20:00:00Z"), ZoneId.of("Asia/Kolkata"))).get();
        assertThat(result.windowStart()).isEqualTo(LocalDate.of(2026,12,30));
        assertThat(result.windowEnd()).isEqualTo(LocalDate.of(2027,1,5));
        assertThat(result.today()).extracting(e -> e.fullName()).containsExactly("Asha Kumar", "Zoya Kumar");
        assertThat(result.upcoming()).extracting(e -> e.birthday()).containsExactly(LocalDate.of(2027,1,5));
        assertThat(result.today().get(0).designation()).isEqualTo("Officer");
        verify(repository).findBirthdayWallEmployees(eq(List.of(EmployeeStatus.ACTIVE, EmployeeStatus.ON_PROBATION, EmployeeStatus.ON_LEAVE, EmployeeStatus.SUSPENDED)),
                argThat(days -> days.contains(1230) && days.contains(105) && !days.contains(106)));
    }
    @Test void includesLeapDayOnlyWhenItOccursInTheWindow() {
        when(repository.findBirthdayWallEmployees(anyCollection(), anyCollection())).thenReturn(List.of(employee("Asha", LocalDate.of(1992,2,29))));
        var leap = new BirthdayWallService(repository, Clock.fixed(Instant.parse("2028-02-27T12:00:00Z"), ZoneId.of("Asia/Kolkata"))).get();
        assertThat(leap.upcoming()).hasSize(1);
        assertThat(leap.upcoming().get(0).birthday()).isEqualTo(LocalDate.of(2028,2,29));
        var normal = new BirthdayWallService(repository, Clock.fixed(Instant.parse("2027-02-27T12:00:00Z"), ZoneId.of("Asia/Kolkata"))).get();
        assertThat(normal.upcoming()).isEmpty();
    }
    @Test void returnsEmptySectionsWhenThereAreNoBirthdays() {
        when(repository.findBirthdayWallEmployees(anyCollection(), anyCollection())).thenReturn(List.of());
        var result = new BirthdayWallService(repository, Clock.fixed(Instant.parse("2026-10-25T12:00:00Z"), ZoneId.of("Asia/Kolkata"))).get();
        assertThat(result.today()).isEmpty();
        assertThat(result.upcoming()).isEmpty();
    }
}
