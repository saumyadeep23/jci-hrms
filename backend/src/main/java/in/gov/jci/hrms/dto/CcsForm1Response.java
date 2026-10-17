package in.gov.jci.hrms.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** GOI CCS Form 1 unified EL leave register for one employee/calendar year. */
public record CcsForm1Response(
        Long employeeId,
        String employeeCode,
        String employeeName,
        String designation,
        int calendarYear,
        BigDecimal openingElCredit,
        BigDecimal advanceElCredit,
        BigDecimal eolDeduction,
        List<CcsForm1Transaction> availedTransactions,
        BigDecimal closingElCredit,
        BigDecimal separateElCredit,
        BigDecimal totalElCredit
) {
    public record CcsForm1Transaction(
            LocalDate fromDate,
            LocalDate toDate,
            String type,
            BigDecimal enjoyableDebited,
            BigDecimal encashableDebited,
            String orderRef
    ) {
    }
}
