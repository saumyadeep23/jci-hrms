package in.gov.jci.hrms.service;
import in.gov.jci.hrms.entity.Employee; import java.math.BigDecimal; import java.time.LocalDate;
/** Clean boundary for authoritative EOL-without-medical/unauthorised-absence/dies-non events. */
public interface QualifyingLeaveReductionProvider {
 BigDecimal qualifyingDays(Employee employee, LocalDate from, LocalDate to);

 /** Days of the range spent on leave whose policy rule declares that the absence earns neither EL nor HPL (Sabbatical Leave). Default: none. */
 /**
  * Dies-non days of the range: UNAUTHORISED ABSENCE recorded by the FINALISED payroll attendance snapshot (ABSENT / HALF_DAY_ABSENT / unresolved-then-rejected missed punches) and late
  * attendance penalties that fell to LWP. Only HR-finalised attendance counts - an un-finalised or noisy punch record never reduces an entitlement. Default: none.
  */
 default BigDecimal diesNonDays(Employee employee, LocalDate from, LocalDate to) { return BigDecimal.ZERO; }

 default BigDecimal sabbaticalDays(Employee employee, LocalDate from, LocalDate to) { return BigDecimal.ZERO; }
}
