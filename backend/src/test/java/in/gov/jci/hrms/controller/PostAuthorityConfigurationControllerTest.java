package in.gov.jci.hrms.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.dto.PostAuthorityConfigurationApprovalDto;
import in.gov.jci.hrms.dto.PostAuthorityConfigurationRequestResponse;
import in.gov.jci.hrms.dto.PostAuthorityConfigurationSubmitDto;
import in.gov.jci.hrms.dto.PostAuthorityResolutionResponse;
import in.gov.jci.hrms.entity.AssignmentType;
import in.gov.jci.hrms.entity.PostAuthorityConfigurationRequestStatus;
import in.gov.jci.hrms.entity.PostAuthorityConfigurationRequestType;
import in.gov.jci.hrms.entity.PostAuthorityType;
import in.gov.jci.hrms.security.RbacSecurity;
import in.gov.jci.hrms.service.PostAuthorityConfigurationService;
import in.gov.jci.hrms.service.PostAuthorityResolver;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * POST-08: PostAuthorityConfigurationController slice tests.
 *
 * RBAC model (all via hasPostManagementPermission, HO/ALL_JCI scope):
 *   Maker   = POST_AUTHORITY_SUBMIT
 *   Checker = POST_AUTHORITY_APPROVE
 *   Reader  = POST_AUTHORITY_VIEW (AUDITOR, DIRECTOR, CMD)
 */
@WebMvcTest(PostAuthorityConfigurationController.class)
@Import(WebMvcSecuritySliceConfig.class)
@WithMockUser
class PostAuthorityConfigurationControllerTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;

    @MockBean private PostAuthorityConfigurationService service;
    @MockBean(name = "rbac") private RbacSecurity rbac;

    // ---- permission helpers ----

    private void grantSubmit() {
        when(rbac.hasPostManagementPermission(any(), eq("POST_AUTHORITY_SUBMIT"))).thenReturn(true);
    }

    private void grantApprove() {
        when(rbac.hasPostManagementPermission(any(), eq("POST_AUTHORITY_APPROVE"))).thenReturn(true);
    }

    private void grantView() {
        when(rbac.hasPostManagementPermission(any(), eq("POST_AUTHORITY_VIEW"))).thenReturn(true);
    }

    // ---- response factories ----

    private PostAuthorityConfigurationRequestResponse draftResponse() {
        return new PostAuthorityConfigurationRequestResponse(
                1L, "CR-AUTHORITY-2026-000001", PostAuthorityConfigurationRequestType.CREATE, PostAuthorityType.DIRECTOR,
                10L, "HO-HRD-E3-0001", "HO-HRD-E3-0001", "HR Officer",
                null, null, null, null, null, null, null, null,
                null, null, null, null,
                PostAuthorityConfigurationRequestStatus.DRAFT,
                null, null, null, null, null,
                0L, Instant.now(), Instant.now());
    }

    private PostAuthorityConfigurationRequestResponse submittedResponse() {
        return new PostAuthorityConfigurationRequestResponse(
                1L, "CR-AUTHORITY-2026-000001", PostAuthorityConfigurationRequestType.CREATE, PostAuthorityType.DIRECTOR,
                10L, "HO-HRD-E3-0001", "HO-HRD-E3-0001", "HR Officer",
                null, 5L, "HR Division", null, null, null, null, null,
                LocalDate.of(2026, 1, 1), null, "ORDER/2026/1", null,
                PostAuthorityConfigurationRequestStatus.SUBMITTED,
                "maker@jci", Instant.now(), null, null, null,
                1L, Instant.now(), Instant.now());
    }

    private PostAuthorityConfigurationRequestResponse approvedResponse() {
        return new PostAuthorityConfigurationRequestResponse(
                1L, "CR-AUTHORITY-2026-000001", PostAuthorityConfigurationRequestType.CREATE, PostAuthorityType.DIRECTOR,
                10L, "HO-HRD-E3-0001", "HO-HRD-E3-0001", "HR Officer",
                null, 5L, "HR Division", null, null, null, null, null,
                LocalDate.of(2026, 1, 1), null, "ORDER/2026/1", null,
                PostAuthorityConfigurationRequestStatus.APPROVED,
                "maker@jci", Instant.now(), "checker@jci", Instant.now(), "confirmed",
                2L, Instant.now(), Instant.now());
    }

    private PostAuthorityConfigurationRequestResponse returnedResponse() {
        return new PostAuthorityConfigurationRequestResponse(
                1L, "CR-AUTHORITY-2026-000001", PostAuthorityConfigurationRequestType.CREATE, PostAuthorityType.DIRECTOR,
                10L, "HO-HRD-E3-0001", "HO-HRD-E3-0001", "HR Officer",
                null, 5L, "HR Division", null, null, null, null, null,
                LocalDate.of(2026, 1, 1), null, "ORDER/2026/1", null,
                PostAuthorityConfigurationRequestStatus.RETURNED,
                "maker@jci", Instant.now(), "checker@jci", Instant.now(), "Please attach order copy",
                2L, Instant.now(), Instant.now());
    }

    private PostAuthorityConfigurationSubmitDto submitDto() {
        return new PostAuthorityConfigurationSubmitDto(5L, null, null, null,
                LocalDate.of(2026, 1, 1), null, "ORDER/2026/1", null);
    }

    // ================================================================ createDraft

    @Test
    void createDraft_withSubmitPermission_returns201() throws Exception {
        grantSubmit();
        when(service.createDraft(eq(PostAuthorityType.DIRECTOR), any(), eq(10L), isNull(), anyString()))
                .thenReturn(draftResponse());

        mockMvc.perform(post("/api/v1/authority-configuration-requests")
                        .param("authorityType", "DIRECTOR")
                        .param("postId", "10"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/v1/authority-configuration-requests/1"))
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.authorityType").value("DIRECTOR"));
    }

    @Test
    void createDraft_withoutPermission_returns403() throws Exception {
        mockMvc.perform(post("/api/v1/authority-configuration-requests")
                        .param("authorityType", "DIRECTOR")
                        .param("postId", "10"))
                .andExpect(status().isForbidden());
    }

    // ================================================================ submit

    @Test
    void submit_withSubmitPermission_returns200() throws Exception {
        grantSubmit();
        when(service.submit(eq(1L), any(), anyString())).thenReturn(submittedResponse());

        mockMvc.perform(post("/api/v1/authority-configuration-requests/1/submit")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(submitDto())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUBMITTED"));
    }

    @Test
    void submit_withoutPermission_returns403() throws Exception {
        mockMvc.perform(post("/api/v1/authority-configuration-requests/1/submit")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(submitDto())))
                .andExpect(status().isForbidden());
    }

    // ================================================================ withdraw

    @Test
    void withdraw_withSubmitPermission_returns200() throws Exception {
        grantSubmit();
        PostAuthorityConfigurationRequestResponse withdrawn = new PostAuthorityConfigurationRequestResponse(
                1L, "CR-AUTHORITY-2026-000001", PostAuthorityConfigurationRequestType.CREATE, PostAuthorityType.DIRECTOR,
                10L, "HO-HRD-E3-0001", "HO-HRD-E3-0001", "HR Officer",
                null, null, null, null, null, null, null, null,
                null, null, null, null,
                PostAuthorityConfigurationRequestStatus.WITHDRAWN,
                "maker@jci", Instant.now(), null, null, null,
                0L, Instant.now(), Instant.now());
        when(service.withdraw(eq(1L), anyString())).thenReturn(withdrawn);

        mockMvc.perform(post("/api/v1/authority-configuration-requests/1/withdraw"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("WITHDRAWN"));
    }

    @Test
    void withdraw_withoutPermission_returns403() throws Exception {
        mockMvc.perform(post("/api/v1/authority-configuration-requests/1/withdraw"))
                .andExpect(status().isForbidden());
    }

    // ================================================================ approve / reject / return

    @Test
    void approve_withApprovePermission_returns200() throws Exception {
        grantApprove();
        when(service.approve(eq(1L), any(), anyString())).thenReturn(approvedResponse());

        mockMvc.perform(post("/api/v1/authority-configuration-requests/1/approve")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new PostAuthorityConfigurationApprovalDto(1L, "confirmed"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"));
    }

    @Test
    void approve_withoutPermission_returns403() throws Exception {
        mockMvc.perform(post("/api/v1/authority-configuration-requests/1/approve")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new PostAuthorityConfigurationApprovalDto(1L, null))))
                .andExpect(status().isForbidden());
    }

    @Test
    void approve_submitPermissionCannotApprove_returns403() throws Exception {
        grantSubmit();

        mockMvc.perform(post("/api/v1/authority-configuration-requests/1/approve")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new PostAuthorityConfigurationApprovalDto(1L, null))))
                .andExpect(status().isForbidden());
    }

    @Test
    void reject_withApprovePermission_returns200() throws Exception {
        grantApprove();
        PostAuthorityConfigurationRequestResponse rejected = new PostAuthorityConfigurationRequestResponse(
                1L, "CR-AUTHORITY-2026-000001", PostAuthorityConfigurationRequestType.CREATE, PostAuthorityType.DIRECTOR,
                10L, "HO-HRD-E3-0001", "HO-HRD-E3-0001", "HR Officer",
                null, 5L, "HR Division", null, null, null, null, null,
                LocalDate.of(2026, 1, 1), null, "ORDER/2026/1", null,
                PostAuthorityConfigurationRequestStatus.REJECTED,
                "maker@jci", Instant.now(), "checker@jci", Instant.now(), "Not compliant",
                2L, Instant.now(), Instant.now());
        when(service.reject(eq(1L), any(), anyString())).thenReturn(rejected);

        mockMvc.perform(post("/api/v1/authority-configuration-requests/1/reject")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new PostAuthorityConfigurationApprovalDto(1L, "Not compliant"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"));
    }

    @Test
    void reject_withoutPermission_returns403() throws Exception {
        mockMvc.perform(post("/api/v1/authority-configuration-requests/1/reject")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new PostAuthorityConfigurationApprovalDto(1L, "Not compliant"))))
                .andExpect(status().isForbidden());
    }

    @Test
    void returnToMaker_withApprovePermission_returns200() throws Exception {
        grantApprove();
        when(service.returnToMaker(eq(1L), any(), anyString())).thenReturn(returnedResponse());

        mockMvc.perform(post("/api/v1/authority-configuration-requests/1/return")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new PostAuthorityConfigurationApprovalDto(1L, "Please attach order copy"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RETURNED"));
    }

    @Test
    void returnToMaker_withoutPermission_returns403() throws Exception {
        mockMvc.perform(post("/api/v1/authority-configuration-requests/1/return")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new PostAuthorityConfigurationApprovalDto(1L, "Please attach order copy"))))
                .andExpect(status().isForbidden());
    }

    // ================================================================ reads

    @Test
    void getById_withViewPermission_returns200() throws Exception {
        grantView();
        when(service.getRequestById(1L)).thenReturn(draftResponse());

        mockMvc.perform(get("/api/v1/authority-configuration-requests/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.requestNumber").value("CR-AUTHORITY-2026-000001"));
    }

    @Test
    void getById_withoutPermission_returns403() throws Exception {
        mockMvc.perform(get("/api/v1/authority-configuration-requests/1"))
                .andExpect(status().isForbidden());
    }

    @Test
    void list_withViewPermission_returns200() throws Exception {
        grantView();
        when(service.listRequests(any(), any(), any())).thenReturn(new PageImpl<>(List.of(draftResponse()), PageRequest.of(0, 20), 1));

        mockMvc.perform(get("/api/v1/authority-configuration-requests"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].requestNumber").value("CR-AUTHORITY-2026-000001"));
    }

    @Test
    void list_withoutPermission_returns403() throws Exception {
        mockMvc.perform(get("/api/v1/authority-configuration-requests"))
                .andExpect(status().isForbidden());
    }

    // ================================================================ resolution preview (non-mutating)

    @Test
    void resolve_withViewPermission_returns200_andNeverThrowsForVacant() throws Exception {
        grantView();
        PostAuthorityResolver.Resolution vacant = new PostAuthorityResolver.Resolution(
                PostAuthorityType.DPC_MANAGER, PostAuthorityResolver.ScopeKey.dpc(3L), LocalDate.of(2026, 1, 1),
                PostAuthorityResolver.ResolutionStatus.VACANT, null, null, null, (AssignmentType) null,
                "NO_AUTHORITY_CONFIGURED", "No effective DPC_MANAGER configuration exists for this scope.");
        when(service.previewResolution(eq(PostAuthorityType.DPC_MANAGER), isNull(), isNull(), eq(3L), any()))
                .thenReturn(PostAuthorityResolutionResponse.from(vacant));

        mockMvc.perform(get("/api/v1/authority-configuration-requests/resolve")
                        .param("authorityType", "DPC_MANAGER")
                        .param("dpcId", "3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("VACANT"))
                .andExpect(jsonPath("$.holderEmployeeCode").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.reasonCode").value("NO_AUTHORITY_CONFIGURED"));
    }

    @Test
    void resolve_withoutPermission_returns403() throws Exception {
        mockMvc.perform(get("/api/v1/authority-configuration-requests/resolve")
                        .param("authorityType", "DPC_MANAGER")
                        .param("dpcId", "3"))
                .andExpect(status().isForbidden());
    }
}
