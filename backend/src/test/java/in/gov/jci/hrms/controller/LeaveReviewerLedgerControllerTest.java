package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.LeaveApplicationRepository;
import in.gov.jci.hrms.security.LeaveApplicationSecurity;
import in.gov.jci.hrms.service.LeaveLedgerEntryService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import java.util.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(LeaveReviewerLedgerController.class)
@Import(WebMvcSecuritySliceConfig.class)
class LeaveReviewerLedgerControllerTest {
    @Autowired MockMvc mvc;
    @MockBean LeaveApplicationRepository applications;
    @MockBean LeaveLedgerEntryService ledger;
    @MockBean(name="leaveSec") LeaveApplicationSecurity security;
    @Test void assignedOfficerWithoutHrOrFinanceRoleCanReadOnlyTheApplicationsApplicant() throws Exception {
        when(security.isCurrentAssignee(any(),eq(150L))).thenReturn(true);
        LeaveApplication app=mock(LeaveApplication.class); Employee employee=mock(Employee.class);
        when(app.getEmployee()).thenReturn(employee); when(employee.getId()).thenReturn(2808L);
        when(applications.findById(150L)).thenReturn(Optional.of(app)); when(ledger.listForEmployee(2808L)).thenReturn(List.of());
        mvc.perform(get("/api/v1/leaves/150/applicant-ledger").param("employeeId","9999").with(jwt())).andExpect(status().isOk());
        verify(ledger).listForEmployee(2808L); verify(ledger,never()).listForEmployee(9999L);
    }
    @Test void unrelatedOfficerCannotReadLedger() throws Exception {
        mvc.perform(get("/api/v1/leaves/150/applicant-ledger").with(jwt())).andExpect(status().isForbidden());
        verifyNoInteractions(applications,ledger);
    }
    @Test void anonymousCannotReadLedger() throws Exception {
        mvc.perform(get("/api/v1/leaves/150/applicant-ledger")).andExpect(status().isUnauthorized());
        verifyNoInteractions(applications,ledger);
    }
}
