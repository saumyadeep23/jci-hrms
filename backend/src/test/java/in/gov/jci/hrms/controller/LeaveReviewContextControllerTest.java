package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.security.LeaveApplicationSecurity;
import in.gov.jci.hrms.service.LeaveReviewContextService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(LeaveReviewContextController.class)
@Import(WebMvcSecuritySliceConfig.class)
class LeaveReviewContextControllerTest {
    @Autowired MockMvc mvc;
    @MockBean LeaveReviewContextService service;
    @MockBean(name="leaveSec") LeaveApplicationSecurity security;
    @Test void anonymousCannotReadContext() throws Exception {
        mvc.perform(get("/api/v1/leave-workbench/leaves/100/review-context")).andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
    }
    @Test void unrelatedOfficerCannotReadApplicantBalancesOrTeamCounts() throws Exception {
        when(security.isCurrentAssignee(any(),eq(100L))).thenReturn(false);
        mvc.perform(get("/api/v1/leave-workbench/leaves/100/review-context").with(jwt())).andExpect(status().isForbidden());
        verifyNoInteractions(service);
    }
    @Test void assignedOfficerCanReadAndDateIsValidated() throws Exception {
        when(security.isCurrentAssignee(any(),eq(100L))).thenReturn(true);
        mvc.perform(get("/api/v1/leave-workbench/leaves/100/review-context").param("from","2026-11-09").with(jwt())).andExpect(status().isOk());
        verify(service).get(100L,java.time.LocalDate.of(2026,11,9));
        mvc.perform(get("/api/v1/leave-workbench/leaves/100/review-context").param("from","invalid").with(jwt())).andExpect(status().isBadRequest());
    }
}
