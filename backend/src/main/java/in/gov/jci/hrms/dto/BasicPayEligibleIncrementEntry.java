package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.BasicPayIncrementType;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * One employee's row in the Annual Increment Batch Run's eligible-selection grid.
 *
 * <p>{@code eligibility} distinguishes REGULAR_ELIGIBLE (present on the 1st), HELD_ELIGIBLE
 * (absent on the 1st, reported back within the month - still selectable this run),
 * ALREADY_EFFECTED (an ANNUAL_INCREMENT fixation already exists for this increment year -
 * disabled/unselectable), and EXCEPTION (withheld for an active disciplinary case, or no
 * attendance evidence of reporting back within the month - disabled/unselectable).
 */
public record BasicPayEligibleIncrementEntry(
        Long employeeId,
        String employeeCode,
        String employeeName,
        String grade,
        String attendanceReference,
        LocalDate incrementDueDate,
        LocalDate effectiveDate,
        BigDecimal currentBasicPay,
        BigDecimal incrementAmount,
        BigDecimal newBasicPay,
        String eligibility,
        BasicPayIncrementType incrementType,
        boolean selectable,
        String remarks
) {
}
