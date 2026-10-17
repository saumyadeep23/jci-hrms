package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.PostGradeScaleOption;
import in.gov.jci.hrms.dto.PostMasterDataOption;
import in.gov.jci.hrms.security.RbacSecurity;
import in.gov.jci.hrms.service.PostManagementMasterLookupService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * AG-01: HR_ADMIN_PERS (POST_REQUEST_SUBMIT) can load exactly the master-data choices the Post Requests form needs,
 * and nobody without that permission can - holding other Post Management permissions is not enough.
 */
@WebMvcTest(PostManagementMasterLookupController.class)
@Import(WebMvcSecuritySliceConfig.class)
@WithMockUser
class PostManagementMasterLookupControllerTest {

    private static final List<String> PATHS = List.of("departments", "designations", "grade-scales", "regional-offices", "dpcs");

    @Autowired private MockMvc mockMvc;

    @MockBean private PostManagementMasterLookupService service;
    @MockBean(name = "rbac") private RbacSecurity rbac;

    private void grantMaker() {
        when(rbac.hasPostManagementPermission(any(), eq("POST_REQUEST_SUBMIT"))).thenReturn(true);
    }

    @Test
    void everyEndpoint_withoutPermission_returns403() throws Exception {
        for (String path : PATHS) {
            mockMvc.perform(get("/api/v1/post-management/lookups/" + path)).andExpect(status().isForbidden());
        }
        verifyNoInteractions(service);
    }

    @Test
    void everyEndpoint_withOnlyOtherPostManagementPermissions_returns403() throws Exception {
        for (String other : List.of("POST_MASTER_VIEW", "POST_REQUEST_VIEW", "POST_REQUEST_APPROVE", "POST_ROSTER_SUBMIT",
                "POST_MOVEMENT_SUBMIT", "POST_REPORT_VIEW")) {
            when(rbac.hasPostManagementPermission(any(), eq(other))).thenReturn(true);
        }

        for (String path : PATHS) {
            mockMvc.perform(get("/api/v1/post-management/lookups/" + path)).andExpect(status().isForbidden());
        }
        verifyNoInteractions(service);
    }

    @Test
    void maker_loadsDepartmentsDesignationsOfficesAndDpcs_asIdAndLabelOnly() throws Exception {
        grantMaker();
        when(service.departments()).thenReturn(List.of(new PostMasterDataOption(1L, "IT")));
        when(service.designations()).thenReturn(List.of(new PostMasterDataOption(2L, "Manager")));
        when(service.regionalOffices()).thenReturn(List.of(new PostMasterDataOption(3L, "Kolkata")));
        when(service.dpcs()).thenReturn(List.of(new PostMasterDataOption(4L, "Siliguri DPC")));

        for (String path : List.of("departments", "designations", "regional-offices", "dpcs")) {
            mockMvc.perform(get("/api/v1/post-management/lookups/" + path))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$[0].id").exists())
                    .andExpect(jsonPath("$[0].label").exists())
                    // exactly id + label - no description, code, audit or other master columns
                    .andExpect(jsonPath("$[0].length()").value(2));
        }
        mockMvc.perform(get("/api/v1/post-management/lookups/departments")).andExpect(jsonPath("$[0].label").value("IT"));
    }

    @Test
    void maker_loadsGradeScales_asCodeAndLabelOnly() throws Exception {
        grantMaker();
        when(service.gradeScales()).thenReturn(List.of(new PostGradeScaleOption("E3", "E3 — E-3 (IDA)")));

        mockMvc.perform(get("/api/v1/post-management/lookups/grade-scales"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].scaleCode").value("E3"))
                .andExpect(jsonPath("$[0].label").value("E3 — E-3 (IDA)"))
                .andExpect(jsonPath("$[0].length()").value(2))
                .andExpect(jsonPath("$[0].minimumBasic").doesNotExist());
    }
}
