package in.gov.jci.hrms.service;
import org.junit.jupiter.api.Test; import java.math.BigDecimal; import java.time.LocalDate; import static org.assertj.core.api.Assertions.assertThat;
class StatutoryLeaveAccrualServiceTest {
 @Test void elFullHalfCredits15(){assertThat(StatutoryLeaveAccrualService.creditFor("EL",LocalDate.of(2020,1,1),LocalDate.of(2027,1,1))).isEqualByComparingTo("15");}
 @Test void hplFullHalfCredits10(){assertThat(StatutoryLeaveAccrualService.creditFor("HPL",LocalDate.of(2020,1,1),LocalDate.of(2027,7,1))).isEqualByComparingTo("10");}
 @Test void midMonthJoinerExcludesFractionalJoiningMonth(){assertThat(StatutoryLeaveAccrualService.creditFor("EL",LocalDate.of(2027,2,16),LocalDate.of(2027,1,1))).isEqualByComparingTo("10.0");}
 @Test void firstDayJoinerCountsCompleteJoiningMonth(){assertThat(StatutoryLeaveAccrualService.creditFor("EL",LocalDate.of(2027,2,1),LocalDate.of(2027,1,1))).isEqualByComparingTo("12.5");}
 @Test void hplCompletedMonthsPreserveConfiguredPrecision(){assertThat(StatutoryLeaveAccrualService.creditFor("HPL",LocalDate.of(2027,2,16),LocalDate.of(2027,1,1))).isEqualByComparingTo(new BigDecimal("6.66666667"));}
}
