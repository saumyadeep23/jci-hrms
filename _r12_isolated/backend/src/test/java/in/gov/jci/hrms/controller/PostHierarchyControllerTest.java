package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.PostHierarchyDiagnosticsResponse;
import in.gov.jci.hrms.dto.PostHierarchyIssue;
import in.gov.jci.hrms.dto.PostHierarchyIssueCode;
import in.gov.jci.hrms.dto.PostHierarchyPreviewResponse;
import in.gov.jci.hrms.entity.PostCreationRequestStatus;
import in.gov.jci.hrms.entity.PostCreationRequestType;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.security.RbacSecurity;
import in.gov.jci.hrms.service.PostHierarchyDiagnosticService;
import in.gov.jci.hrms.service.PostHierarchyPreviewService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(PostHierarchyController.class)
@Import(WebMvcSecuritySliceConfig.class)
@WithMockUser
class PostHierarchyControllerTest {

    @Autowired private MockMvc mockMvc;

    @MockBean private PostHierarchyDiagnosticService diagnosticService;
    @MockBean private PostHierarchyPreviewService previewService;

    @MockBean(name = "rbac")
    private RbacSecurity rbac;

    private void grantView() {
        when(rbac.hasPostManagementPermission(any(), eq("POST_REQUEST_VIEW"))).thenReturn(true);
    }

    // ---------------------------------------------------------------- diagnostics

    @Test
    void diagnostics_withoutPermission_returns403() throws Exception {
        mockMvc.perform(get("/api/v1/post-management/hierarchy/diagnostics"))
                .andExpect(status().isForbidden());
    }

    @Test
    void diagnostics_withPermission_returnsOk() throws Exception {
        grantView();
        when(diagnosticService.diagnose()).thenReturn(
                new PostHierarchyDiagnosticsResponse(Instant.now(), 10, 0, List.of()));

        mockMvc.perform(get("/api/v1/post-management/hierarchy/diagnostics"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalActiveScanned").value(10))
                .andExpect(jsonPath("$.issueCount").value(0))
                .andExpect(jsonPath("$.issues").isArray());
    }

    @Test
    void diagnostics_withIssues_returnsIssueList() throws Exception {
        grantView();
        var issue = new PostHierarchyIssue(
                5L, "PC-001", "Finance Manager",
                PostHierarchyIssueCode.MISSING_OP_REPORTING,
                "Active post has no operational reporting parent.", null, null);
        when(diagnosticService.diagnose()).thenReturn(
                new PostHierarchyDiagnosticsResponse(Instant.now(), 20, 1, List.of(issue)));

        mockMvc.perform(get("/api/v1/post-management/hierarchy/diagnostics"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.issueCount").value(1))
                .andExpect(jsonPath("$.issues[0].issueCode").value("MISSING_OP_REPORTING"))
                .andExpect(jsonPath("$.issues[0].postCode").value("PC-001"));
    }

    // ---------------------------------------------------------------- preview

    @Test
    void preview_withoutPermission_returns403() throws Exception {
        mockMvc.perform(get("/api/v1/post-management/hierarchy/preview/99"))
                .andExpect(status().isForbidden());
    }

    @Test
    void preview_notFound_returns404() throws Exception {
        grantView();
        when(previewService.preview(99L))
                .thenThrow(new MasterDataNotFoundException("PostCreationRequest", 99L));

        mockMvc.perform(get("/api/v1/post-management/hierarchy/preview/99"))
                .andExpect(status().isNotFound());
    }

    @Test
    void preview_withPermission_returnsPreview() throws Exception {
        grantView();
        var preview = new PostHierarchyPreviewResponse(
                1L, "PCRQ-2026-000001",
                PostCreationRequestType.IDENTITY_CHANGE,
                PostCreationRequestStatus.PENDING_APPROVAL,
                42L, "PC-042", "Finance Director",
                10L, "Managing Director",
                null, null,
                null, null,
                10L, "Managing Director",
                null, null,
                null, null,
                true, "EMP-001",
                2, List.of(
                        new PostHierarchyPreviewResponse.AffectedPost(100L, "PC-100", "Asst Finance"),
                        new PostHierarchyPreviewResponse.AffectedPost(101L, "PC-101", "Finance Officer")),
                List.of("Operational reporting parent will change."));

        when(previewService.preview(1L)).thenReturn(preview);

        mockMvc.perform(get("/api/v1/post-management/hierarchy/preview/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.requestId").value(1))
                .andExpect(jsonPath("$.requestType").value("IDENTITY_CHANGE"))
                .andExpect(jsonPath("$.hasActiveIncumbent").value(true))
                .andExpect(jsonPath("$.incumbentEmployeeCode").value("EMP-001"))
                .andExpect(jsonPath("$.affectedDescendantCount").value(2))
                .andExpect(jsonPath("$.affectedDescendants[0].postCode").value("PC-100"))
                .andExpect(jsonPath("$.routingImpactWarnings").isArray());
    }
}
