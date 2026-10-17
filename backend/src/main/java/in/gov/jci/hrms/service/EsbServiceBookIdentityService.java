package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EsbMaster;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.EsbMasterRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Allocates the immutable organisation-wide Service Book identifier. */
@Service
public class EsbServiceBookIdentityService {
    private final JdbcTemplate jdbc;
    private final EmployeeRepository employees;
    private final EsbMasterRepository masters;
    public EsbServiceBookIdentityService(JdbcTemplate jdbc, EmployeeRepository employees, EsbMasterRepository masters) { this.jdbc=jdbc; this.employees=employees; this.masters=masters; }

    @Transactional
    public String allocateServiceBookNumber(Long employeeId, Integer joiningYear, String createdBy) {
        if (employeeId == null || joiningYear == null || createdBy == null || createdBy.isBlank()) throw new IllegalArgumentException("employeeId, joiningYear and createdBy are required");
        if (masters.existsByEmployeeIdAndActiveTrue(employeeId)) throw new IllegalStateException("An active Service Book already exists for employee " + employeeId);
        Employee employee = employees.findById(employeeId).orElseThrow(() -> new IllegalArgumentException("Employee not found: " + employeeId));
        String number = jdbc.queryForObject("select generate_next_esb_number(?)", String.class, joiningYear);
        if (number == null || !number.matches("\\d+/" + joiningYear)) throw new IllegalStateException("Database returned an invalid Service Book number");
        long sequence = Long.parseLong(number.substring(0, number.indexOf('/')));
        masters.save(new EsbMaster(employee, number, sequence, joiningYear, createdBy.trim()));
        return number;
    }
}
