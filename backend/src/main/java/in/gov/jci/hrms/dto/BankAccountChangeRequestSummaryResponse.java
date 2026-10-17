package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.BankAccountStatus;
import in.gov.jci.hrms.entity.EmployeeBankAccount;
import in.gov.jci.hrms.util.BankAccountMasking;

import java.time.Instant;

/** HR review QUEUE projection - account number masked (Spec Section 9/18); see EmployeeBankAccountResponse's javadoc for why the detail view differs. */
public record BankAccountChangeRequestSummaryResponse(
        Long id,
        Long employeeId,
        String employeeName,
        String bankName,
        String maskedAccountNumber,
        BankAccountStatus status,
        String reason,
        Instant createdAt,
        Long scrutinizedById,
        Instant scrutinizedAt
) {
    public static BankAccountChangeRequestSummaryResponse from(EmployeeBankAccount account) {
        return new BankAccountChangeRequestSummaryResponse(
                account.getId(),
                account.getEmployee().getId(),
                account.getEmployee().getFullName(),
                account.getBankName(),
                BankAccountMasking.maskAccountNumber(account.getBankAccountNumber()),
                account.getStatus(),
                account.getReason(),
                account.getCreatedAt(),
                account.getScrutinizedBy() != null ? account.getScrutinizedBy().getId() : null,
                account.getScrutinizedAt()
        );
    }
}
