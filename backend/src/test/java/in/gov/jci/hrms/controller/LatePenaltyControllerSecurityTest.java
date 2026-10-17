package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.security.RbacSecurity;
import in.gov.jci.hrms.service.LatePenaltyCondonationService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Late-attendance penalty RBAC gate: authority comes ONLY from the DB-backed granular permissions (resolved through the "rbac" bean, in scope of the
 * employee the penalty belongs to). SYSTEM_ADMIN / SUPER_ADMIN / HR_ADMIN by role name alone reach nothing; an employee without the permission is refused.
 */
@WebMvcTest(LatePenaltyController.class)
@Import(WebMvcSecuritySliceConfig.class)
class LatePenaltyControllerSecurityTest {
    @Autowired private MockMvc mvc;
    @MockBean private LatePenaltyCondonationService service;
    @MockBean(name = "rbac") private RbacSecurity rbac;

    private static final String CORRECTION = "{\"reason\":\"Clock skew on the biometric device\"}";

    @Test @WithMockUser(roles = {"SYSTEM_ADMIN", "SUPER_ADMIN", "HR_ADMIN"})
    void queue_byRoleNameAlone_isForbidden_noSystemAdminBypass() throws Exception {
        mvc.perform(get("/api/v1/attendance/late-penalties/queue")).andExpect(status().isForbidden());
        verify(service, never()).queue(any(), any(), any(), any(), any(), any(), any());
    }

    @Test @WithMockUser(roles = "USER")
    void queue_withTheViewPermission_isAllowed() throws Exception {
        when(rbac.hasPermission(any(), eq("ATTENDANCE_LATE_CONDONATION_VIEW"))).thenReturn(true);
        when(service.queue(any(), any(), any(), any(), any(), nullable(Long.class), any())).thenReturn(List.of());
        mvc.perform(get("/api/v1/attendance/late-penalties/queue")).andExpect(status().isOk());
    }

    @Test @WithMockUser(roles = {"SYSTEM_ADMIN", "HR_ADMIN"})
    void administrativeCorrection_withoutTheReversePermission_isForbidden() throws Exception {
        mvc.perform(post("/api/v1/attendance/late-penalties/5/administrative-correction").contentType(MediaType.APPLICATION_JSON).content(CORRECTION)).andExpect(status().isForbidden());
        verify(service, never()).administrativeCorrection(anyLong(), any(), any());
    }

    @Test @WithMockUser(roles = "USER")
    void administrativeCorrection_permissionHeldButNotInScopeOfTheEmployee_isForbidden() throws Exception {
        when(rbac.hasPermission(any(), eq("ATTENDANCE_CL_PENALTY_REVERSE"))).thenReturn(true);
        when(service.employeeIdOfPenalty(5L)).thenReturn(77L);
        when(rbac.hasPermissionInScope(any(), eq("ATTENDANCE_CL_PENALTY_REVERSE"), eq(77L))).thenReturn(false);
        mvc.perform(post("/api/v1/attendance/late-penalties/5/administrative-correction").contentType(MediaType.APPLICATION_JSON).content(CORRECTION)).andExpect(status().isForbidden());
        verify(service, never()).administrativeCorrection(anyLong(), any(), any());
    }

    @Test @WithMockUser(roles = "USER")
    void administrativeCorrection_permissionHeldInScope_reachesTheService_andTheReasonIsMandatoryAtTheApi() throws Exception {
        when(rbac.hasPermission(any(), eq("ATTENDANCE_CL_PENALTY_REVERSE"))).thenReturn(true);
        when(service.employeeIdOfPenalty(5L)).thenReturn(77L);
        when(rbac.hasPermissionInScope(any(), eq("ATTENDANCE_CL_PENALTY_REVERSE"), eq(77L))).thenReturn(true);
        mvc.perform(post("/api/v1/attendance/late-penalties/5/administrative-correction").contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"\"}")).andExpect(status().isBadRequest());
        try { mvc.perform(post("/api/v1/attendance/late-penalties/5/administrative-correction").contentType(MediaType.APPLICATION_JSON).content(CORRECTION)); } catch (Exception ignored) { /* response building of a mock result */ }
        verify(service).administrativeCorrection(eq(5L), eq("Clock skew on the biometric device"), nullable(Long.class));
    }

    @Test @WithMockUser(roles = {"SYSTEM_ADMIN", "HR_ADMIN"})
    void decision_withoutTheApprovePermission_isPassedToTheServiceAsNotHoldingIt_soOnlyTheDesignatedApproverCouldDecide() throws Exception {
        when(service.employeeIdOfRequest(9L)).thenReturn(77L);
        when(rbac.hasPermissionInScope(any(), eq("ATTENDANCE_LATE_CONDONATION_APPROVE"), eq(77L))).thenReturn(false);
        try { mvc.perform(patch("/api/v1/attendance/late-penalties/condonation-requests/9/decision").contentType(MediaType.APPLICATION_JSON).content("{\"approve\":true,\"remarks\":\"ok\"}")); } catch (Exception ignored) { /* mock result */ }
        verify(service).decide(eq(9L), eq(true), eq("ok"), nullable(Long.class), eq(false));
    }

    @Test @WithMockUser(roles = "USER")
    void decision_withTheApprovePermissionInScope_isPassedThrough() throws Exception {
        when(service.employeeIdOfRequest(9L)).thenReturn(77L);
        when(rbac.hasPermissionInScope(any(), eq("ATTENDANCE_LATE_CONDONATION_APPROVE"), eq(77L))).thenReturn(true);
        try { mvc.perform(patch("/api/v1/attendance/late-penalties/condonation-requests/9/decision").contentType(MediaType.APPLICATION_JSON).content("{\"approve\":false,\"remarks\":\"no evidence\"}")); } catch (Exception ignored) { /* mock result */ }
        verify(service).decide(eq(9L), eq(false), eq("no evidence"), nullable(Long.class), eq(true));
    }

    @Test
    void anonymousIsRejected() throws Exception {
        mvc.perform(get("/api/v1/attendance/late-penalties/mine")).andExpect(status().isUnauthorized());
    }
}
