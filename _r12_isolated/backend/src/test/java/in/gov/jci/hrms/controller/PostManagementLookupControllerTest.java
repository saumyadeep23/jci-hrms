package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.EmployeeLookupPurpose;
import in.gov.jci.hrms.dto.EmployeeLookupResponse;
import in.gov.jci.hrms.dto.PostLookupPurpose;
import in.gov.jci.hrms.dto.PostLookupResponse;
import in.gov.jci.hrms.entity.VacancyStatus;
import in.gov.jci.hrms.security.RbacSecurity;
import in.gov.jci.hrms.service.PostManagementLookupService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * P7 usability correction: the Post Management lookup endpoints behind the searchable selectors.
 * The purpose fixes the permission, so holding one workflow's permission never opens another workflow's
 * lookup, and the employee lookup exposes only the selector fields.
 */
@WebMvcTest(PostManagementLookupController.class)
@Import(WebMvcSecuritySliceConfig.class)
@WithMockUser
class PostManagementLookupControllerTest {

    @Autowired private MockMvc mockMvc;

    @MockBean private PostManagementLookupService service;
    @MockBean(name = "rbac") private RbacSecurity rbac;

    private void grant(String permission) {
        when(rbac.hasPostManagementPermission(any(), eq(permission))).thenReturn(true);
    }

    private PostLookupResponse vacantPost() {
        return new PostLookupResponse(20L, "1000000004", "HO-IT-E3-004", "LEG-4", "Manager (IT)",
                "IT", "E3", VacancyStatus.VACANT, null);
    }

    // ---------------------------------------------------------------- posts

    @Test
    void posts_withoutAnyPermission_returns403_forEveryPurpose() throws Exception {
        for (PostLookupPurpose purpose : PostLookupPurpose.values()) {
            mockMvc.perform(get("/api/v1/post-management/lookups/posts")
                            .param("q", "HO").param("purpose", purpose.name()))
                    .andExpect(status().isForbidden());
        }
        verify(service, never()).searchPosts(any(), any(), any(), org.mockito.ArgumentMatchers.anyInt(), org.mockito.ArgumentMatchers.anyInt());
    }

    @Test
    void posts_eachPurposeRequiresItsOwnWorkflowPermission() throws Exception {
        for (PostLookupPurpose purpose : PostLookupPurpose.values()) {
            org.mockito.Mockito.reset(rbac);
            grant(purpose.requiredPermission());
            when(service.searchPosts(any(), eq(purpose), any(), org.mockito.ArgumentMatchers.anyInt(), org.mockito.ArgumentMatchers.anyInt()))
                    .thenReturn(new PageImpl<>(List.of(vacantPost()), PageRequest.of(0, 15), 1));

            mockMvc.perform(get("/api/v1/post-management/lookups/posts")
                            .param("q", "HO-IT").param("purpose", purpose.name()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.content[0].businessPostCode").value("HO-IT-E3-004"));
        }
    }

    @Test
    void posts_holdingAnotherWorkflowsPermission_isNotEnough() throws Exception {
        grant("POST_MASTER_VIEW");
        grant("POST_ROSTER_VIEW");
        grant("POST_REQUEST_VIEW");

        mockMvc.perform(get("/api/v1/post-management/lookups/posts")
                        .param("q", "HO").param("purpose", "MOVEMENT_DESTINATION_SUBSTANTIVE"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/post-management/lookups/posts")
                        .param("q", "HO").param("purpose", "ROSTER_MAPPING"))
                .andExpect(status().isForbidden());
    }

    @Test
    void posts_returnsReadableBusinessFields_andIncumbentSummary() throws Exception {
        grant("POST_MOVEMENT_SUBMIT");
        PostLookupResponse occupied = new PostLookupResponse(21L, "1000000005", "HO-IT-E3-005", null, "Sr. Manager (IT)",
                "IT", "E3", VacancyStatus.OCCUPIED, new PostLookupResponse.Incumbent("2801", "SAUMYADEEP GHOSH"));
        when(service.searchPosts(eq("2801"), eq(PostLookupPurpose.MOVEMENT_DESTINATION_NON_SUBSTANTIVE), isNull(),
                org.mockito.ArgumentMatchers.anyInt(), org.mockito.ArgumentMatchers.anyInt()))
                .thenReturn(new PageImpl<>(List.of(occupied), PageRequest.of(0, 15), 1));

        mockMvc.perform(get("/api/v1/post-management/lookups/posts")
                        .param("q", "2801").param("purpose", "MOVEMENT_DESTINATION_NON_SUBSTANTIVE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].title").value("Sr. Manager (IT)"))
                .andExpect(jsonPath("$.content[0].departmentName").value("IT"))
                .andExpect(jsonPath("$.content[0].designationTitle").value("E3"))
                .andExpect(jsonPath("$.content[0].vacancyStatus").value("OCCUPIED"))
                .andExpect(jsonPath("$.content[0].incumbent.employeeCode").value("2801"))
                .andExpect(jsonPath("$.content[0].incumbent.employeeName").value("SAUMYADEEP GHOSH"));
    }

    @Test
    void posts_unknownPurpose_returns400() throws Exception {
        mockMvc.perform(get("/api/v1/post-management/lookups/posts")
                        .param("q", "HO").param("purpose", "EVERYTHING"))
                .andExpect(status().isBadRequest());
    }

    // ---------------------------------------------------------------- employees

    @Test
    void employees_withoutPermission_returns403_forEveryPurpose() throws Exception {
        for (EmployeeLookupPurpose purpose : EmployeeLookupPurpose.values()) {
            mockMvc.perform(get("/api/v1/post-management/lookups/employees")
                            .param("q", "2801").param("purpose", purpose.name()))
                    .andExpect(status().isForbidden());
        }
        verify(service, never()).searchEmployees(any(), any(), org.mockito.ArgumentMatchers.anyInt(), org.mockito.ArgumentMatchers.anyInt());
    }

    @Test
    void employees_liaisonOfficerPurposeRequiresRosterSubmit_notMovementSubmit() throws Exception {
        grant("POST_MOVEMENT_SUBMIT");

        mockMvc.perform(get("/api/v1/post-management/lookups/employees")
                        .param("q", "2801").param("purpose", "LIAISON_OFFICER"))
                .andExpect(status().isForbidden());
    }

    @Test
    void employees_exposeOnlyTheSelectorFields() throws Exception {
        grant("POST_MOVEMENT_SUBMIT");
        when(service.searchEmployees(eq("2801"), eq(EmployeeLookupPurpose.MOVEMENT),
                org.mockito.ArgumentMatchers.anyInt(), org.mockito.ArgumentMatchers.anyInt()))
                .thenReturn(new PageImpl<>(List.of(new EmployeeLookupResponse(
                        8L, "2801", "SAUMYADEEP GHOSH", "Manager",
                        new EmployeeLookupResponse.CurrentPost(20L, "HO-IT-E3-004", "Manager (IT)"))),
                        PageRequest.of(0, 15), 1));

        mockMvc.perform(get("/api/v1/post-management/lookups/employees")
                        .param("q", "2801").param("purpose", "MOVEMENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].employeeCode").value("2801"))
                .andExpect(jsonPath("$.content[0].fullName").value("SAUMYADEEP GHOSH"))
                .andExpect(jsonPath("$.content[0].currentPost.businessPostCode").value("HO-IT-E3-004"))
                // exactly id, employeeCode, fullName, designationTitle, currentPost - nothing personal or statutory
                .andExpect(jsonPath("$.content[0].length()").value(5))
                .andExpect(jsonPath("$.content[0].pan").doesNotExist())
                .andExpect(jsonPath("$.content[0].aadhaar").doesNotExist())
                .andExpect(jsonPath("$.content[0].dateOfBirth").doesNotExist())
                .andExpect(jsonPath("$.content[0].email").doesNotExist());
    }
}
