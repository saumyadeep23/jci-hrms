package in.gov.jci.hrms.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.dto.PostApprovalRequestDto;
import in.gov.jci.hrms.dto.PostCreationRequestDto;
import in.gov.jci.hrms.dto.PostCreationRequestResponse;
import in.gov.jci.hrms.dto.PostRejectRequestDto;
import in.gov.jci.hrms.entity.PostCreationRequestStatus;
import in.gov.jci.hrms.entity.PostCreationRequestType;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.security.RbacSecurity;
import in.gov.jci.hrms.service.PostCreationRequestService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.time.LocalDate;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * POST-03: PostCreationRequestController slice tests.
 *
 * All permission checks use @rbac.hasPostManagementPermission (HO/ALL_JCI scope).
 * The mock bean's default return value is false, so any test that doesn't call a grant helper
 * expects 403.
 */
@WebMvcTest(PostCreationRequestController.class)
@Import(WebMvcSecuritySliceConfig.class)
@WithMockUser
class PostCreationRequestControllerTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;

    @MockBean private PostCreationRequestService service;

    @MockBean(name = "rbac")
    private RbacSecurity rbac;

    private void grantSubmit() {
        when(rbac.hasPostManagementPermission(any(), eq("POST_REQUEST_SUBMIT"))).thenReturn(true);
    }

    private void grantApprove() {
        when(rbac.hasPostManagementPermission(any(), eq("POST_REQUEST_APPROVE"))).thenReturn(true);
    }

    private void grantView() {
        when(rbac.hasPostManagementPermission(any(), eq("POST_REQUEST_VIEW"))).thenReturn(true);
    }

    private void grantWithdraw() {
        when(rbac.hasPostManagementPermission(any(), eq("POST_REQUEST_WITHDRAW"))).thenReturn(true);
    }

    private PostCreationRequestResponse pendingResponse() {
        return new PostCreationRequestResponse(
                1L, "PCRQ-2026-000001", PostCreationRequestType.CREATE_POST,
                PostCreationRequestStatus.PENDING_APPROVAL,
                null, null, "Finance Manager", 10L, "Finance", 20L, "Manager",
                null, null, null, null, "HO", "E3", true,
                LocalDate.now(), "ORD-001", "Required", "maker@jci", Instant.now(),
                null, null, null, 0L, Instant.now(),
                null, null, null, null, null, null);
    }

    // ---- submit (POST_REQUEST_SUBMIT) ----

    @Test
    void submit_withSubmitPermission_returns201() throws Exception {
        grantSubmit();
        when(service.submit(any(), anyString())).thenReturn(pendingResponse());

        PostCreationRequestDto dto = new PostCreationRequestDto(
                PostCreationRequestType.CREATE_POST, null, "Finance Manager",
                10L, 20L, null, null, "E3", true, LocalDate.now(), null, "Required",
                null, null, null);

        mockMvc.perform(post("/api/v1/post-requests")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(dto)))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/v1/post-requests/1"))
                .andExpect(jsonPath("$.status").value("PENDING_APPROVAL"));
    }

    @Test
    void submit_withoutSubmitPermission_returns403() throws Exception {
        // No grantSubmit() — rbac returns false
        PostCreationRequestDto dto = new PostCreationRequestDto(
                PostCreationRequestType.CREATE_POST, null, "Finance Manager",
                10L, 20L, null, null, "E3", true, LocalDate.now(), null, "Required",
                null, null, null);

        mockMvc.perform(post("/api/v1/post-requests")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(dto)))
                .andExpect(status().isForbidden());
    }

    // ---- approve (POST_REQUEST_APPROVE) ----

    @Test
    void approve_withApprovePermission_returns200() throws Exception {
        grantApprove();
        PostCreationRequestResponse approved = new PostCreationRequestResponse(
                1L, "PCRQ-2026-000001", PostCreationRequestType.CREATE_POST,
                PostCreationRequestStatus.APPROVED,
                null, null, "Finance Manager", 10L, "Finance", 20L, "Manager",
                null, null, null, null, "HO", "E3", true,
                LocalDate.now(), "ORD-001", "Required", "maker@jci", Instant.now(),
                "checker@jci", Instant.now(), "looks good", 1L, Instant.now(),
                null, null, null, null, null, null);
        when(service.approve(anyLong(), anyLong(), anyString(), anyString())).thenReturn(approved);

        mockMvc.perform(post("/api/v1/post-requests/1/approve")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new PostApprovalRequestDto(0L, "looks good"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.reviewedBy").value("checker@jci"));
    }

    @Test
    void approve_selfApproval_returns400() throws Exception {
        grantApprove();
        when(service.approve(anyLong(), anyLong(), anyString(), anyString()))
                .thenThrow(new BusinessRuleViolationException("Self-approval is not permitted"));

        mockMvc.perform(post("/api/v1/post-requests/1/approve")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new PostApprovalRequestDto(0L, "approved"))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void approve_withoutApprovePermission_returns403() throws Exception {
        // No grantApprove()
        mockMvc.perform(post("/api/v1/post-requests/1/approve")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new PostApprovalRequestDto(0L, "ok"))))
                .andExpect(status().isForbidden());
    }

    // ---- reject (POST_REQUEST_APPROVE) ----

    @Test
    void reject_withApprovePermission_returns200() throws Exception {
        grantApprove();
        PostCreationRequestResponse rejected = new PostCreationRequestResponse(
                1L, "PCRQ-2026-000001", PostCreationRequestType.CREATE_POST,
                PostCreationRequestStatus.REJECTED,
                null, null, "Finance Manager", 10L, "Finance", 20L, "Manager",
                null, null, null, null, "HO", "E3", true,
                LocalDate.now(), null, "Required", "maker@jci", Instant.now(),
                "checker@jci", Instant.now(), "not justified", 1L, Instant.now(),
                null, null, null, null, null, null);
        when(service.reject(anyLong(), anyLong(), anyString(), anyString())).thenReturn(rejected);

        mockMvc.perform(post("/api/v1/post-requests/1/reject")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new PostRejectRequestDto(0L, "not justified"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"));
    }

    // ---- withdraw (POST_REQUEST_WITHDRAW) ----

    @Test
    void withdraw_withWithdrawPermission_returns200() throws Exception {
        grantWithdraw();
        PostCreationRequestResponse withdrawn = new PostCreationRequestResponse(
                1L, "PCRQ-2026-000001", PostCreationRequestType.CREATE_POST,
                PostCreationRequestStatus.WITHDRAWN,
                null, null, "Finance Manager", 10L, "Finance", 20L, "Manager",
                null, null, null, null, "HO", "E3", true,
                LocalDate.now(), null, "Required", "maker@jci", Instant.now(),
                null, null, null, 1L, Instant.now(),
                null, null, null, null, null, null);
        when(service.withdraw(anyLong(), anyString())).thenReturn(withdrawn);

        mockMvc.perform(post("/api/v1/post-requests/1/withdraw"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("WITHDRAWN"));
    }

    @Test
    void withdraw_withoutWithdrawPermission_returns403() throws Exception {
        mockMvc.perform(post("/api/v1/post-requests/1/withdraw"))
                .andExpect(status().isForbidden());
    }

    // ---- list / getById (POST_REQUEST_VIEW) ----

    @Test
    void list_withViewPermission_returns200() throws Exception {
        grantView();
        mockMvc.perform(get("/api/v1/post-requests"))
                .andExpect(status().isOk());
    }

    @Test
    void list_withoutViewPermission_returns403() throws Exception {
        mockMvc.perform(get("/api/v1/post-requests"))
                .andExpect(status().isForbidden());
    }

    // ---- unauthenticated ----

    @Test
    @org.springframework.security.test.context.support.WithAnonymousUser
    void submit_unauthenticated_returns401() throws Exception {
        mockMvc.perform(post("/api/v1/post-requests")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized());
    }
}
