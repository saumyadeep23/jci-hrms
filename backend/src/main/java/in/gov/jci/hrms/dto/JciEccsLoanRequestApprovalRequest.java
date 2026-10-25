package in.gov.jci.hrms.dto;

import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;

/** Approval decision for a JciEccsLoanRequest. effectiveDate becomes the real createLoan/restructure/
 * topUp call's sanction/disbursement/effective date - chosen by the reviewer, never the employee. */
public record JciEccsLoanRequestApprovalRequest(@NotNull LocalDate effectiveDate, String remarks, Long expectedVersion) {
}
