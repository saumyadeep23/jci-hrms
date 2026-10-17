package in.gov.jci.hrms.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Basic Pay Register row - the regular employee's basic pay as effective on the register's
 * "as on date" (defaults to today), not necessarily the employee's current fixation.
 */
public record BasicPayRegisterEntry(
        Long employeeId,
        String employeeCode,
        String employeeName,
        String designation,
        String grade,
        BigDecimal basicPay,
        LocalDate effectiveDate,
        String lastPayEvent,
        String status
) {
}
