package in.gov.jci.hrms.service;
import in.gov.jci.hrms.entity.Employee; import org.springframework.stereotype.Component; import java.math.BigDecimal; import java.time.LocalDate;
/** No fake late-attendance proxy: remains zero until an authoritative event source is configured. */
@Component
public class NoConfiguredLeaveReductionProvider implements QualifyingLeaveReductionProvider {
 public BigDecimal qualifyingDays(Employee employee,LocalDate from,LocalDate to){return BigDecimal.ZERO;}
}
