package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.ServiceBookEventResponse;
import in.gov.jci.hrms.security.EmployeeSecurity;
import in.gov.jci.hrms.security.RbacSecurity;
import in.gov.jci.hrms.security.SecurityConfig;
import in.gov.jci.hrms.service.LegacyMigrationService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Service Book timeline gate: the caller's own Service Book (SELF), or another employee's ONLY through the DB-backed SERVICE_BOOK_VIEW permission evaluated in the target's scope by the
 * central RbacSecurity. No JWT role name (HR_ADMIN, SYSTEM_ADMIN, SUPER_ADMIN) grants anything on its own. The real scope semantics (ALL_JCI / OFFICE / HO / SELF / REGION fail-closed)
 * are proved end to end in ServiceBookGateCSecurityIT.
 */
@WebMvcTest(ServiceBookController.class)
@Import({WebMvcSecuritySliceConfig.class, EmployeeSecurity.class})
class ServiceBookControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private LegacyMigrationService legacyMigrationService;
    @MockBean
    private in.gov.jci.hrms.service.StationLeaveService stationLeaveService;
    @MockBean(name = "rbac")
    private RbacSecurity rbac;

    @Test
    void timeline_withTheServiceBookViewPermissionInScope_returns200() throws Exception {
        when(legacyMigrationService.getServiceBookTimeline(5L)).thenReturn(List.<ServiceBookEventResponse>of());
        when(rbac.hasPermissionInScope(any(), eq("SERVICE_BOOK_VIEW"), eq(5L))).thenReturn(true);

        mockMvc.perform(get("/api/service-book/5/timeline")
                        .with(jwt().jwt(builder -> builder.claim("employee_id", "9")).authorities(new SimpleGrantedAuthority("ROLE_USER"))))
                .andExpect(status().isOk());
        verify(rbac).hasPermissionInScope(any(), eq("SERVICE_BOOK_VIEW"), eq(5L));
    }

    @Test
    void timeline_withoutThePermissionInScope_returns403() throws Exception {
        when(rbac.hasPermissionInScope(any(), eq("SERVICE_BOOK_VIEW"), eq(5L))).thenReturn(false);

        mockMvc.perform(get("/api/service-book/5/timeline")
                        .with(jwt().jwt(builder -> builder.claim("employee_id", "9")).authorities(new SimpleGrantedAuthority("ROLE_USER"))))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = {"HR_ADMIN", "SUPER_ADMIN", "SYSTEM_ADMIN"})
    void timeline_aRoleNameAloneGrantsNothing_returns403() throws Exception {
        mockMvc.perform(get("/api/service-book/5/timeline"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithAnonymousUser
    void timeline_withoutAuthentication_returns401() throws Exception {
        mockMvc.perform(get("/api/service-book/5/timeline"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void timeline_asSelf_returns200() throws Exception {
        when(legacyMigrationService.getServiceBookTimeline(5L)).thenReturn(List.<ServiceBookEventResponse>of());

        mockMvc.perform(get("/api/service-book/5/timeline")
                        .with(jwt().jwt(builder -> builder.claim("employee_id", "5"))
                                .authorities(new SimpleGrantedAuthority("ROLE_EMPLOYEE"))))
                .andExpect(status().isOk());
    }

    @Test
    void timeline_asDifferentEmployee_returns403() throws Exception {
        mockMvc.perform(get("/api/service-book/5/timeline")
                        .with(jwt().jwt(builder -> builder.claim("employee_id", "6"))
                                .authorities(new SimpleGrantedAuthority("ROLE_EMPLOYEE"))))
                .andExpect(status().isForbidden());
    }
}
