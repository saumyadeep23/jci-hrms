package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.BirthdayWallResponse;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeStatus;
import in.gov.jci.hrms.repository.EmployeeRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.util.*;
import java.util.stream.IntStream;

@Service
@Transactional(readOnly = true)
public class BirthdayWallService {
    private final EmployeeRepository employees;
    private final Clock clock;
    @org.springframework.beans.factory.annotation.Autowired
    public BirthdayWallService(EmployeeRepository employees) {
        this(employees, Clock.system(ZoneId.of("Asia/Kolkata")));
    }
    BirthdayWallService(EmployeeRepository employees, Clock clock) {
        this.employees = employees;
        this.clock = clock;
    }
    public BirthdayWallResponse get() {
        LocalDate today = LocalDate.now(clock);
        List<LocalDate> dates = IntStream.range(0, 7).mapToObj(today::plusDays).toList();
        Map<Integer, LocalDate> occurrences = new HashMap<>();
        dates.forEach(date -> occurrences.put(date.getMonthValue() * 100 + date.getDayOfMonth(), date));
        List<BirthdayWallResponse.Entry> entries = employees.findBirthdayWallEmployees(
                List.of(EmployeeStatus.ACTIVE, EmployeeStatus.ON_PROBATION, EmployeeStatus.ON_LEAVE, EmployeeStatus.SUSPENDED), occurrences.keySet())
                .stream().filter(employee -> employee.getDateOfBirth() != null)
                .map(employee -> entry(employee, occurrences))
                .filter(Objects::nonNull)
                .sorted(Comparator.comparing(BirthdayWallResponse.Entry::birthday)
                        .thenComparing(BirthdayWallResponse.Entry::fullName, String.CASE_INSENSITIVE_ORDER)).toList();
        return new BirthdayWallResponse(today, today.plusDays(6),
                entries.stream().filter(entry -> entry.birthday().equals(today)).toList(),
                entries.stream().filter(entry -> entry.birthday().isAfter(today)).toList());
    }
    private BirthdayWallResponse.Entry entry(Employee employee, Map<Integer, LocalDate> occurrences) {
        LocalDate dob = employee.getDateOfBirth();
        LocalDate birthday = occurrences.get(dob.getMonthValue() * 100 + dob.getDayOfMonth());
        if (birthday == null) return null;
        String posting = employee.getDepartmentalPurchaseCentre() != null ? employee.getDepartmentalPurchaseCentre().getName()
                : employee.getRegionalOffice() != null ? employee.getRegionalOffice().getName() : "Posting not configured";
        return new BirthdayWallResponse.Entry(employee.getFullName(),
                employee.getDesignation() == null ? "Designation not configured" : employee.getDesignation().getTitle(), posting, birthday);
    }
}
