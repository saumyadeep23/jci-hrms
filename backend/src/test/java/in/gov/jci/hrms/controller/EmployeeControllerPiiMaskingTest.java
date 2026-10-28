package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.EmployeeRequest;
import in.gov.jci.hrms.dto.EmployeeResponse;
import in.gov.jci.hrms.entity.EmployeeStatus;
import in.gov.jci.hrms.entity.Gender;
import in.gov.jci.hrms.entity.MaritalStatus;
import in.gov.jci.hrms.entity.Salutation;
import in.gov.jci.hrms.security.EmployeeSecurity;
import in.gov.jci.hrms.security.PiiAccessAuditLogger;
import in.gov.jci.hrms.security.RbacSecurity;
import in.gov.jci.hrms.security.SecurityConfig;
import in.gov.jci.hrms.service.Employee360Service;
import in.gov.jci.hrms.service.EmployeeService;
import in.gov.jci.hrms.service.EmployeeServiceBookService;
import in.gov.jci.hrms.service.SuperannuationExtensionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.time.LocalDate;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** VAPT remediation (RVAPT-H2/SEC-027): EmployeeController's own PAN-masking behaviour, independent of EmployeeControllerTest's broader coverage. */
@WebMvcTest(EmployeeController.class)
@Import({WebMvcSecuritySliceConfig.class, EmployeeSecurity.class})
class EmployeeControllerPiiMaskingTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean private EmployeeService employeeService;
    @MockBean private Employee360Service employee360Service;
    @MockBean private EmployeeServiceBookService employeeServiceBookService;
    @MockBean private SuperannuationExtensionService superannuationExtensionService;
    @MockBean private in.gov.jci.hrms.service.SeparatedEmployeeDirectoryService separatedEmployeeDirectoryService;
    @MockBean private in.gov.jci.hrms.service.PimsDomainLockGuard pimsDomainLockGuard;
    @MockBean(name = "rbac") private RbacSecurity rbac;
    @MockBean private PiiAccessAuditLogger piiAccessAuditLogger;

    private EmployeeResponse fullResponse;

    @BeforeEach
    void setUp() {
        when(rbac.hasHrDirectoryRoleInScope(any(), any())).thenReturn(true);
        EmployeeRequest request = new EmployeeRequest(
                Salutation.MS, "Asha", null, "Rao", Gender.FEMALE, LocalDate.of(1990, 5, 1), MaritalStatus.SINGLE, null,
                "Indian", null, "ABCDE1234F", "CPF00001", null, "123456789012", "asha.rao@example.com", null, "9876543210", null,
                LocalDate.of(2024, 1, 15), 10L, 20L, 30L, 40L, 50L,
                EmployeeStatus.ACTIVE, false, null, null, null, null, null, null, null, null, null, null, null
        );
        Instant now = Instant.now();
        fullResponse = new EmployeeResponse(
                1L, "0001", "EMP000001", null, request.salutation(), request.firstName(), request.middleName(), request.lastName(),
                request.firstName() + " " + request.lastName(), request.gender(), request.dateOfBirth(), request.maritalStatus(),
                request.bloodGroup(), request.nationality(), request.motherTongue(), request.panNumber(), "XXXX-XXXX-9012",
                request.personalEmail(), request.officialEmail(), request.phone(), request.officialMobile(),
                request.dateOfJoining(),
                request.departmentId(), "Engineering",
                request.designationId(), "Backend Developer",
                request.roId(), "Delhi RO",
                request.dpcId(), "Delhi DPC 1",
                request.payScaleId(), "E1",
                request.status(),
                request.geofenceExempted(), "REGIONAL_OFFICE",
                now, now, null, null, null, null, null, false, false, false, null,
                null, null, null, null, null, null, null, null, null, null
        );
        when(employeeService.getById(1L)).thenReturn(fullResponse);
    }

    @Test
    @WithMockUser(roles = "HR_ADMIN")
    void nonPrivilegedReviewer_seesPanMaskedToLast4() throws Exception {
        when(rbac.mayViewUnmaskedEmployeePii(any(), eq(1L))).thenReturn(false);

        mockMvc.perform(get("/api/employees/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.panNumber").value("XXXXXX234F"));

        verify(piiAccessAuditLogger, org.mockito.Mockito.never()).logUnmaskedAccess(any(), any(), any(), any());
    }

    @Test
    @WithMockUser(roles = "HR_ADMIN")
    void hrAdminReviewer_seesFullPan_andAccessIsLogged() throws Exception {
        when(rbac.mayViewUnmaskedEmployeePii(any(), eq(1L))).thenReturn(true);

        mockMvc.perform(get("/api/employees/1")
                        .with(jwt().jwt(builder -> builder.claim("employee_id", "999"))
                                .authorities(new SimpleGrantedAuthority("ROLE_HR_ADMIN"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.panNumber").value("ABCDE1234F"));

        verify(piiAccessAuditLogger).logUnmaskedAccess(eq("panNumber"), eq("Employee"), eq(1L), any());
    }

    @Test
    void employeeViewingOwnRecord_seesFullPan_andNothingIsLogged() throws Exception {
        when(rbac.mayViewUnmaskedEmployeePii(any(), eq(1L))).thenReturn(true);

        mockMvc.perform(get("/api/employees/1")
                        .with(jwt().jwt(builder -> builder.claim("employee_id", "1"))
                                .authorities(new SimpleGrantedAuthority("ROLE_EMPLOYEE"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.panNumber").value("ABCDE1234F"));

        verify(piiAccessAuditLogger, org.mockito.Mockito.never()).logUnmaskedAccess(any(), any(), any(), any());
    }
}
