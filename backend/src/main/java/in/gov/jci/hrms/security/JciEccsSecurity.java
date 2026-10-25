package in.gov.jci.hrms.security;

import in.gov.jci.hrms.entity.JciEccsLoanRequest;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.service.JciEccsLoanService;
import in.gov.jci.hrms.repository.JciEccsLoanRepository;
import in.gov.jci.hrms.repository.JciEccsLoanRequestRepository;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

/** Self-access check for JCIECCS member-facing reads (financial-position, My Loans) and for the
 * employee's own loan requests (merged "Loans & Advances" dashboard) - mirrors LoanSecurity.isSelf. */
@Component("jciEccsSec")
public class JciEccsSecurity {

    private final JciEccsLoanRepository loanRepository;
    private final EmployeeRepository employeeRepository;
    private final JciEccsLoanService loanService;
    private final JciEccsLoanRequestRepository loanRequestRepository;

    public JciEccsSecurity(JciEccsLoanRepository loanRepository, JciEccsLoanRequestRepository loanRequestRepository,
                           EmployeeRepository employeeRepository, JciEccsLoanService loanService) {
        this.loanRepository = loanRepository;
        this.employeeRepository = employeeRepository;
        this.loanService = loanService;
        this.loanRequestRepository = loanRequestRepository;
    }

    public boolean isSelf(Authentication authentication, Long employeeId) {
        Long callerEmployeeId = SecurityUtils.currentEmployeeId(authentication);
        return callerEmployeeId != null && callerEmployeeId.equals(employeeId);
    }

    /** Use the same HRMS-id/legacy personnel-code membership mapping as My Loans and previews. */
    public boolean isSelfLoan(Authentication authentication, Long loanId) {
        Long callerEmployeeId = SecurityUtils.currentEmployeeId(authentication);
        if (callerEmployeeId == null) {
            return false;
        }
        if (loanId == null) return false;
        return employeeRepository.findById(callerEmployeeId)
                .flatMap(loanService::findMembership)
                .map(member -> loanRepository.existsByIdAndMember_Id(loanId, member.getId()))
                .orElse(false);
    }

    public boolean isSelfRequest(Authentication authentication, Long requestId) {
        Long callerEmployeeId = SecurityUtils.currentEmployeeId(authentication);
        if (callerEmployeeId == null) {
            return false;
        }
        return loanRequestRepository.findById(requestId)
                .map(JciEccsLoanRequest::getEmployeeId)
                .map(callerEmployeeId::equals)
                .orElse(false);
    }
}
