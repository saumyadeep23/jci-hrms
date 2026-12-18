package in.gov.jci.hrms.controller;
import in.gov.jci.hrms.dto.CombinedLeavePeriodRequest;
import in.gov.jci.hrms.security.RbacSecurity;
import in.gov.jci.hrms.service.CombinedLeavePeriodService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
@WebMvcTest(CombinedLeavePeriodController.class)
@Import(WebMvcSecuritySliceConfig.class)
class CombinedLeavePeriodControllerTest {
    @Autowired MockMvc mvc; @MockBean CombinedLeavePeriodService service; @MockBean(name="rbac") RbacSecurity rbac;
    final String json="{\"startDate\":\"2026-11-06\",\"endDate\":\"2026-11-10\",\"rhHolidayId\":28,\"reason\":\"Family event\",\"employeeId\":999}";
    @Test void derivesEmployeeIdentityFromPrincipalForPreviewAndSubmission() throws Exception {
        when(rbac.hasPermission(any(),eq("LEAVE_SELF_APPLY"))).thenReturn(true);
        mvc.perform(post("/api/leave-applications/combined/period/preview").with(jwt().jwt(j->j.claim("employee_id","8"))).contentType("application/json").content(json)).andExpect(status().isOk());
        verify(service).preview(any(CombinedLeavePeriodRequest.class),eq(8L));
        mvc.perform(post("/api/leave-applications/combined/period").with(jwt().jwt(j->j.claim("employee_id","8"))).contentType("application/json").content(json)).andExpect(status().isOk());
        verify(service).submit(any(CombinedLeavePeriodRequest.class),eq(8L));
    }
    @Test void unauthorizedRequestsCannotCreateAnySegment() throws Exception {
        mvc.perform(post("/api/leave-applications/combined/period").with(jwt()).contentType("application/json").content(json)).andExpect(status().isForbidden());verifyNoInteractions(service);
    }
}
