package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.BankAccountChangeRequestSubmission;
import in.gov.jci.hrms.dto.IfscLookupResponse;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeBankAccount;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.EmployeeBankAccountRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import org.junit.jupiter.api.Test;
import java.util.Optional;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class BankChangeIfscValidationTest {
    @Test
    void savesApiBankDetailsInsteadOfClientSuppliedNames() {
        var accounts = mock(EmployeeBankAccountRepository.class);
        var employees = mock(EmployeeRepository.class);
        var lookup = mock(IfscLookupService.class);
        when(employees.findById(1L)).thenReturn(Optional.of(mock(Employee.class)));
        when(lookup.lookup("SBIN0001234")).thenReturn(new IfscLookupResponse("SBIN0001234", true, "Verified bank", "Verified branch", null));
        when(accounts.saveAndFlush(any(EmployeeBankAccount.class))).thenAnswer(call -> call.getArgument(0));
        var service = new EmployeeBankAccountService(accounts, employees, lookup);
        var request = new BankAccountChangeRequestSubmission("Forged bank", "Forged branch", "001234", "001234", "SBIN0001234", null, "Change");
        var result = service.submitChangeRequest(1L, request);
        assertThat(result.bankName()).isEqualTo("Verified bank");
        assertThat(result.bankBranch()).isEqualTo("Verified branch");
        assertThat(result.bankAccountNumber()).isEqualTo("001234");
        assertThat(result.primaryDisbursal()).isFalse();
    }

    @Test
    void rejectsUnverifiedIfscWithoutSaving() {
        var accounts = mock(EmployeeBankAccountRepository.class);
        var employees = mock(EmployeeRepository.class);
        var lookup = mock(IfscLookupService.class);
        when(employees.findById(1L)).thenReturn(Optional.of(mock(Employee.class)));
        when(lookup.lookup("SBIN0001234")).thenReturn(new IfscLookupResponse("SBIN0001234", false, null, null, "Unavailable"));
        var service = new EmployeeBankAccountService(accounts, employees, lookup);
        var request = new BankAccountChangeRequestSubmission("Forged bank", "Forged branch", "001234", "001234", "SBIN0001234", null, "Change");
        assertThatThrownBy(() -> service.submitChangeRequest(1L, request)).isInstanceOf(BusinessRuleViolationException.class);
        verify(accounts, never()).saveAndFlush(any(EmployeeBankAccount.class));
    }
}
