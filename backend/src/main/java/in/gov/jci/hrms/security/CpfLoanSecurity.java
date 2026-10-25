package in.gov.jci.hrms.security;

import in.gov.jci.hrms.entity.CpfLoanApplication;
import in.gov.jci.hrms.repository.CpfLoanApplicationRepository;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

/** Self-access check for CPF Trust loan self-service reads (merged "Loans & Advances" dashboard's
 * My Loans tab) - mirrors LoanSecurity/JciEccsSecurity's own isSelf pattern. */
@Component("cpfLoanSec")
public class CpfLoanSecurity {

    private final CpfLoanApplicationRepository loanApplicationRepository;

    public CpfLoanSecurity(CpfLoanApplicationRepository loanApplicationRepository) {
        this.loanApplicationRepository = loanApplicationRepository;
    }

    public boolean isSelf(Authentication authentication, Long employeeId) {
        Long callerEmployeeId = SecurityUtils.currentEmployeeId(authentication);
        return callerEmployeeId != null && callerEmployeeId.equals(employeeId);
    }

    public boolean isSelfLoan(Authentication authentication, Long loanId) {
        Long callerEmployeeId = SecurityUtils.currentEmployeeId(authentication);
        if (callerEmployeeId == null) {
            return false;
        }
        return loanApplicationRepository.findById(loanId)
                .map(CpfLoanApplication::getEmployee)
                .map(in.gov.jci.hrms.entity.Employee::getId)
                .map(callerEmployeeId::equals)
                .orElse(false);
    }
}
