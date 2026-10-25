package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.BankAccountStatus;
import in.gov.jci.hrms.entity.BankAccountType;
import in.gov.jci.hrms.entity.EmployeeBankAccount;

import java.time.Instant;
import java.time.LocalDate;

/**
 * Full, unmasked detail - used for an employee's own account list/self-view
 * and the single-request HR review detail (Spec Section 9: masking applies
 * to the broader-visibility QUEUE summary, {@link BankAccountChangeRequestSummaryResponse},
 * not to a detail view an authorized reviewer needs the real number in).
 */
public record EmployeeBankAccountResponse(
        Long id,
        Long employeeId,
        String bankName,
        String bankBranch,
        String bankAccountNumber,
        String bankIfsc,
        BankAccountType accountType,
        boolean primaryDisbursal,
        BankAccountStatus status,
        LocalDate effectiveFrom,
        LocalDate effectiveTo,
        String reason,
        Long requestedById,
        String verifiedBy,
        Instant verifiedAt,
        Long scrutinizedById,
        Instant scrutinizedAt,
        String scrutinyRemarks,
        String rejectionRemarks,
        Long version
) {
    /** VAPT remediation (RVAPT-H2/SEC-027): returns a copy with bankAccountNumber replaced - used by EmployeeBankAccountController.list() to mask it for a viewer who isn't the account's own employee or an HR_ADMIN/HR_ADMIN_PERS reviewer. getForReview (the single-request HR verification detail) is unaffected - see its own javadoc for why that one legitimately needs the real number. */
    public EmployeeBankAccountResponse withBankAccountNumber(String replacementAccountNumber) {
        return new EmployeeBankAccountResponse(id, employeeId, bankName, bankBranch, replacementAccountNumber, bankIfsc,
                accountType, primaryDisbursal, status, effectiveFrom, effectiveTo, reason, requestedById, verifiedBy, verifiedAt,
                scrutinizedById, scrutinizedAt, scrutinyRemarks, rejectionRemarks, version);
    }

    public static EmployeeBankAccountResponse from(EmployeeBankAccount account) {
        return new EmployeeBankAccountResponse(
                account.getId(),
                account.getEmployee().getId(),
                account.getBankName(),
                account.getBankBranch(),
                account.getBankAccountNumber(),
                account.getBankIfsc(),
                account.getAccountType(),
                account.isPrimaryDisbursal(),
                account.getStatus(),
                account.getEffectiveFrom(),
                account.getEffectiveTo(),
                account.getReason(),
                account.getRequestedBy() != null ? account.getRequestedBy().getId() : null,
                account.getVerifiedBy(),
                account.getVerifiedAt(),
                account.getScrutinizedBy() != null ? account.getScrutinizedBy().getId() : null,
                account.getScrutinizedAt(),
                account.getScrutinyRemarks(),
                account.getRejectionRemarks(),
                account.getVersion()
        );
    }
}
