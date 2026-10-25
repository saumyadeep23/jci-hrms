package in.gov.jci.hrms.service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;

/**
 * The declaration window rule, extracted out of EmployeeTaxRegimeDeclarationServiceImpl so
 * TdsDeclarationComplianceService (Employee Declarations compliance bucketing) can reuse the exact
 * same FY/deadline/FY-2026-27-exception logic rather than re-deriving it. Behaviour is unchanged
 * from before the extraction - EmployeeTaxRegimeDeclarationServiceImpl now just delegates here.
 */
final class TaxRegimeDeclarationWindow {

    static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    private static final String EXTENDED_DEADLINE_FINANCIAL_YEAR = "2026-2027";
    private static final ZonedDateTime EXTENDED_DEADLINE = ZonedDateTime.of(2026, 12, 31, 23, 59, 59, 0, IST);

    private TaxRegimeDeclarationWindow() {
    }

    record Window(ZonedDateTime opensAt, ZonedDateTime deadline, boolean open) {
    }

    /** April-March FY label ("2026-2027") from Asia/Kolkata "today" - deliberately never the server/JVM default zone. */
    static String currentFinancialYear(Clock clock) {
        LocalDate today = LocalDate.now(clock);
        int startYear = today.getMonthValue() >= 4 ? today.getYear() : today.getYear() - 1;
        return startYear + "-" + (startYear + 1);
    }

    static Window windowFor(String financialYear, Clock clock) {
        int startYear = Integer.parseInt(financialYear.substring(0, 4));
        ZonedDateTime opensAt = ZonedDateTime.of(startYear, 4, 1, 0, 0, 0, 0, IST);
        ZonedDateTime deadline = EXTENDED_DEADLINE_FINANCIAL_YEAR.equals(financialYear)
                ? EXTENDED_DEADLINE
                : ZonedDateTime.of(startYear, 4, 15, 23, 59, 59, 0, IST);
        Instant now = clock.instant();
        boolean open = !now.isBefore(opensAt.toInstant()) && !now.isAfter(deadline.toInstant());
        return new Window(opensAt, deadline, open);
    }
}
