package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.JciEccsLoanRequest;
import in.gov.jci.hrms.entity.JciEccsLoanRequestStatus;
import in.gov.jci.hrms.entity.JciEccsLoanRequestType;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

public record JciEccsLoanRequestResponse(
        Long id,
        String requestNo,
        Long employeeId,
        String employeeCode,
        String employeeName,
        JciEccsLoanRequestType requestType,
        String productCode,
        Long targetLoanId,
        String targetLoanIssueId,
        BigDecimal requestedAmount,
        Integer requestedTenureMonths,
        String reason,
        JciEccsLoanRequestStatus status,
        Long resultingLoanId,
        String resultingLoanIssueId,
        Long submittedByEmployeeId,
        Instant submittedAt,
        Long reviewedByEmployeeId,
        Instant reviewedAt,
        String reviewRemarks,
        LocalDate effectiveDate,
        Long version
) {
    /** {@code employee} is the caller's own lookup of {@code r.getEmployeeId()} (JciEccsMember stores only
     * a plain employeeId - see its own javadoc on the legacy-personnel-code compatibility fallback - so
     * there is no association to traverse here). Null is tolerated (e.g. a since-deleted employee record)
     * and simply surfaces no name/code rather than failing the response. */
    public static JciEccsLoanRequestResponse from(JciEccsLoanRequest r, Employee employee) {
        return new JciEccsLoanRequestResponse(
                r.getId(), r.getRequestNo(), r.getEmployeeId(),
                employee != null ? employee.getEmployeeCode() : null,
                employee != null ? employee.getFullName() : null,
                r.getRequestType(),
                r.getProduct() != null ? r.getProduct().getProductCode().name() : null,
                r.getTargetLoan() != null ? r.getTargetLoan().getId() : null,
                r.getTargetLoan() != null ? r.getTargetLoan().getLoanIssueId() : null,
                r.getRequestedAmount(), r.getRequestedTenureMonths(), r.getReason(), r.getStatus(),
                r.getResultingLoan() != null ? r.getResultingLoan().getId() : null,
                r.getResultingLoan() != null ? r.getResultingLoan().getLoanIssueId() : null,
                r.getSubmittedByEmployeeId(), r.getSubmittedAt(), r.getReviewedByEmployeeId(), r.getReviewedAt(),
                r.getReviewRemarks(), r.getEffectiveDate(), r.getVersion());
    }
}
