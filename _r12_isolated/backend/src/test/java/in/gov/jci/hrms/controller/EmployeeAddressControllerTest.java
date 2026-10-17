package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.EmployeeAddressRequest;
import in.gov.jci.hrms.entity.AddressType;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.service.EmployeeAddressService;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.mock;

/** Regression: a self-service caller can directly mutate only PRESENT, never Permanent or posting/official records. */
class EmployeeAddressControllerTest {
    private final EmployeeAddressService service = mock(EmployeeAddressService.class);
    private final in.gov.jci.hrms.service.PimsDomainLockGuard lockGuard = mock(in.gov.jci.hrms.service.PimsDomainLockGuard.class);
    private final EmployeeAddressController controller = new EmployeeAddressController(service, lockGuard);

    @Test void verifiedLockedAddressDomain_blocksGenericPut_beforeAnyMutation() {
        org.mockito.Mockito.doThrow(new in.gov.jci.hrms.exception.VerifiedDomainLockedException("locked"))
                .when(lockGuard).assertGenericEditAllowed(1L, in.gov.jci.hrms.entity.PimsVerificationDomain.ADDRESS);
        assertThatThrownBy(() -> controller.upsert(1L, request(AddressType.PRESENT), employee)).isInstanceOf(in.gov.jci.hrms.exception.VerifiedDomainLockedException.class);
        org.mockito.Mockito.verifyNoInteractions(service);
    }
    private final UsernamePasswordAuthenticationToken employee = new UsernamePasswordAuthenticationToken("employee", "n/a", List.of(new SimpleGrantedAuthority("ROLE_EMPLOYEE")));

    private EmployeeAddressRequest request(AddressType type) { return new EmployeeAddressRequest(type, "1 Test Road", null, null, null, "Delhi", "Delhi", "Delhi", "110001"); }

    @Test void selfService_cannotDirectlyMutatePermanentAddress() {
        assertThatThrownBy(() -> controller.upsert(1L, request(AddressType.PERMANENT), employee)).isInstanceOf(BusinessRuleViolationException.class);
    }
    @Test void selfService_canDirectlyMutateOnlyPresentAddress() {
        controller.upsert(1L, request(AddressType.PRESENT), employee);
        verify(service).upsert(eq(1L), any(EmployeeAddressRequest.class));
    }
    @Test void selfService_cannotDirectlyMutateCommunicationAddress() {
        assertThatThrownBy(() -> controller.upsert(1L, request(AddressType.COMMUNICATION), employee)).isInstanceOf(BusinessRuleViolationException.class);
    }
}
