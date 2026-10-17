package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.LeaveLedgerSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** ALMS late-attendance penalty reporting: gross activity is never hidden and only VALIDATED (linked, same-employee, in-period) reversals are netted. */
@SpringBootTest
class AlmsLatePenaltyNettingIT extends LateCondonationFixture {
    @Autowired AlmsReportService alms; @Autowired LatePenaltyReversalService reversals;

    @BeforeEach void setUp() { buildFixture(); balance(hoEmp1, year); balance(hoEmp2, year); balance(fieldEmp, year); }
    @AfterEach void tearDown() { removeAssignments(); }

    private String ids(Long... ids) { return java.util.Arrays.stream(ids).map(String::valueOf).collect(java.util.stream.Collectors.joining(",")); }
    private void reverse(Long debit) { tx.executeWithoutResult(s -> reversals.reverse(debit, LatePenaltyReversalService.Origin.ADMIN_CORRECTION, admin, admin, null, "netting test correction")); }
    private BigDecimal[] pair(Map<Long, BigDecimal[]> m, Long employeeId) { return m.getOrDefault(employeeId, new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO}); }

    @Test void noReversal_grossOnly() {
        penalty(hoEmp1, day(2)); penalty(hoEmp1, day(4));
        var r = pair(alms.latePenaltyGrossAndReversed(ids(hoEmp1.getId()), periodStart, periodEnd), hoEmp1.getId());
        assertThat(r[0]).isEqualByComparingTo("1.0"); assertThat(r[1]).isEqualByComparingTo("0");
    }

    @Test void partialReversal_grossReversedAndNetReconcile() {
        Long first = penalty(hoEmp1, day(2)); penalty(hoEmp1, day(4)); penalty(hoEmp1, day(6));
        reverse(first);
        var r = pair(alms.latePenaltyGrossAndReversed(ids(hoEmp1.getId()), periodStart, periodEnd), hoEmp1.getId());
        assertThat(r[0]).as("gross automatic penalty is not hidden").isEqualByComparingTo("1.5");
        assertThat(r[1]).isEqualByComparingTo("0.5");
        assertThat(r[0].subtract(r[1])).as("net retained penalty").isEqualByComparingTo("1.0");
    }

    @Test void multipleEmployees_areReportedIndependently() {
        Long a = penalty(hoEmp1, day(2)); penalty(hoEmp2, day(3)); penalty(hoEmp2, day(4)); penalty(fieldEmp, day(5));
        reverse(a);
        var m = alms.latePenaltyGrossAndReversed(ids(hoEmp1.getId(), hoEmp2.getId(), fieldEmp.getId()), periodStart, periodEnd);
        assertThat(pair(m, hoEmp1.getId())[0]).isEqualByComparingTo("0.5"); assertThat(pair(m, hoEmp1.getId())[1]).isEqualByComparingTo("0.5");
        assertThat(pair(m, hoEmp2.getId())[0]).isEqualByComparingTo("1.0"); assertThat(pair(m, hoEmp2.getId())[1]).isEqualByComparingTo("0");
        assertThat(pair(m, fieldEmp.getId())[0]).isEqualByComparingTo("0.5"); assertThat(pair(m, fieldEmp.getId())[1]).isEqualByComparingTo("0");
    }

    @Test void periodBoundary_isTheDateOfTheOriginalDebit() {
        Long before = penalty(hoEmp1, periodStart.minusDays(1));      // 25th of the previous payroll month - belongs to the PREVIOUS period
        Long first = penalty(hoEmp1, periodStart);                    // the 26th - first day of this period
        Long last = penalty(hoEmp1, periodEnd);                       // the 25th - last day
        Long after = penalty(hoEmp1, periodEnd.plusDays(1));          // belongs to the NEXT period
        reverse(before); reverse(after); reverse(last);
        var r = pair(alms.latePenaltyGrossAndReversed(ids(hoEmp1.getId()), periodStart, periodEnd), hoEmp1.getId());
        assertThat(r[0]).isEqualByComparingTo("1.0");                 // 26th and 25th only
        assertThat(r[1]).as("only the reversal of an in-period original nets").isEqualByComparingTo("0.5");
        assertThat(first).isNotNull();
    }

    @Test void anUnrelatedRefundEntryIsNeverNetted() {
        penalty(hoEmp1, day(2));
        jdbc.update("insert into leave_ledger_entries(employee_id, leave_type_id, entry_date, delta_days, description, source) values (?,?,?,?,?,?)",
                hoEmp1.getId(), cl.getId(), java.sql.Date.valueOf(day(2)), new BigDecimal("0.5"), "stray refund with no link to any debit", LeaveLedgerSource.ATTENDANCE_PENALTY_REFUND.name());
        var r = pair(alms.latePenaltyGrossAndReversed(ids(hoEmp1.getId()), periodStart, periodEnd), hoEmp1.getId());
        assertThat(r[0]).isEqualByComparingTo("0.5"); assertThat(r[1]).isEqualByComparingTo("0");
    }
}
