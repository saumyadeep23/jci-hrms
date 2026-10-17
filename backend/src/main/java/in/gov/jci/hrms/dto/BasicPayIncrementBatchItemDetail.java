package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.BasicPayIncrementType;

import java.math.BigDecimal;
import java.time.LocalDate;

/** One employee row within a Batch Run History drill-down. */
public record BasicPayIncrementBatchItemDetail(
        String employeeCode,
        String employeeName,
        String attendanceReference,
        LocalDate effectiveDate,
        BigDecimal oldBasicPay,
        BigDecimal newBasicPay,
        BasicPayIncrementType incrementType,
        String status,
        String orderReference,
        String remarks
) {
}
