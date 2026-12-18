package in.gov.jci.hrms.service;
import in.gov.jci.hrms.entity.Employee;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDate;

/** Current access follows the live charge; historical routing follows the immutable tenure ledger. */
@Service
@Transactional(readOnly=true)
public class ExternalOfficerChargeEligibility {
    private final JdbcTemplate jdbc;
    public ExternalOfficerChargeEligibility(JdbcTemplate jdbc) { this.jdbc=jdbc; }
    public boolean eligible(Employee employee,LocalDate on) {
        if(!employee.isExternalOfficer() || employee.hasActiveExternalCharge(on)) return true;
        if(!on.isBefore(ExternalOfficerService.today())) return false;
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM external_officer_tenures WHERE employee_id=? AND charge_from<=? AND (charge_to IS NULL OR charge_to>=?))",
            Boolean.class,employee.getId(),on,on));
    }
}
