package in.gov.jci.hrms.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.dto.RosterMappingApprovalDto;
import in.gov.jci.hrms.dto.RosterMappingRequestResponse;
import in.gov.jci.hrms.dto.RosterMappingSubmitDto;
import in.gov.jci.hrms.entity.PostRosterMappingRequestStatus;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.MasterDataConflictException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.security.RbacSecurity;
import in.gov.jci.hrms.service.PostRosterMappingService;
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
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * POST-06: PostRosterMappingController slice tests.
 *
 * RBAC model (all via hasPostManagementPermission, HO/ALL_JCI scope):
 *   Maker   = POST_ROSTER_SUBMIT
 *   Checker = POST_ROSTER_APPROVE
 *   Reader  = POST_ROSTER_VIEW (AUDITOR, DIRECTOR, CMD)
 *   HR_ADMIN_EST / HR_MAKER_EST: no access
 */
@WebMvcTest(PostRosterMappingController.class)
@Import(WebMvcSecuritySliceConfig.class)
@WithMockUser
class PostRosterMappingControllerTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;

    @MockBean private PostRosterMappingService service;
    @MockBean(name = "rbac") private RbacSecurity rbac;

    // ---- permission helpers ----

    private void grantSubmit() {
        when(rbac.hasPostManagementPermission(any(), eq("POST_ROSTER_SUBMIT"))).thenReturn(true);
    }

    private void grantApprove() {
        when(rbac.hasPostManagementPermission(any(), eq("POST_ROSTER_APPROVE"))).thenReturn(true);
    }

    private void grantView() {
        when(rbac.hasPostManagementPermission(any(), eq("POST_ROSTER_VIEW"))).thenReturn(true);
    }

    // ---- response factories ----

    private RosterMappingRequestResponse draftResponse() {
        return new RosterMappingRequestResponse(
                1L, "CR-ROSTER-2026-000001", 10L, "HO-HRD-E3-0001", "HR Officer",
                null, null, null, null, null, null, null, null, null,
                PostRosterMappingRequestStatus.DRAFT,
                null, null, null, null, null,
                0L, Instant.now(), Instant.now());
    }

    private RosterMappingRequestResponse submittedResponse() {
        return new RosterMappingRequestResponse(
                1L, "CR-ROSTER-2026-000001", 10L, "HO-HRD-E3-0001", "HR Officer",
                "SC", "RP-2025-001", "Test LO", 42L,
                LocalDate.of(2026, 1, 15), LocalDate.of(2026, 4, 1),
                "DoPT Order 2026/1", LocalDate.of(2026, 1, 10), null,
                PostRosterMappingRequestStatus.SUBMITTED,
                "maker@jci", Instant.now(), null, null, null,
                1L, Instant.now(), Instant.now());
    }

    private RosterMappingRequestResponse approvedResponse() {
        return new RosterMappingRequestResponse(
                1L, "CR-ROSTER-2026-000001", 10L, "HO-HRD-E3-0001", "HR Officer",
                "SC", "RP-2025-001", "Test LO", 42L,
                LocalDate.of(2026, 1, 15), LocalDate.of(2026, 4, 1),
                "DoPT Order 2026/1", LocalDate.of(2026, 1, 10), null,
                PostRosterMappingRequestStatus.APPROVED,
                "maker@jci", Instant.now(), "checker@jci", Instant.now(), "Approved",
                2L, Instant.now(), Instant.now());
    }

    private RosterMappingRequestResponse rejectedResponse() {
        return new RosterMappingRequestResponse(
                1L, "CR-ROSTER-2026-000001", 10L, "HO-HRD-E3-0001", "HR Officer",
                "SC", "RP-2025-001", "Test LO", 42L,
                LocalDate.of(2026, 1, 15), LocalDate.of(2026, 4, 1),
                "DoPT Order 2026/1", LocalDate.of(2026, 1, 10), null,
                PostRosterMappingRequestStatus.REJECTED,
                "maker@jci", Instant.now(), "checker@jci", Instant.now(), "Incorrect point",
                2L, Instant.now(), Instant.now());
    }

    private RosterMappingSubmitDto submitDto() {
        return new RosterMappingSubmitDto(
                10L, "SC", "RP-2025-001", "Test LO", 42L,
                LocalDate.of(2026, 1, 15), LocalDate.of(2026, 4, 1),
                "DoPT Order 2026/1", LocalDate.of(2026, 1, 10), null);
    }

    // ================================================================ createDraft

    @Test
    void createDraft_withSubmitPermission_returns201() throws Exception {
        grantSubmit();
        when(service.createDraft(eq(10L), anyString())).thenReturn(draftResponse());

        mockMvc.perform(post("/api/v1/roster-mapping-requests")
                        .param("postId", "10"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/v1/roster-mapping-requests/1"))
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.requestNumber").value("CR-ROSTER-2026-000001"));
    }

    @Test
    void createDraft_withoutPermission_returns403() throws Exception {
        mockMvc.perform(post("/api/v1/roster-mapping-requests")
                        .param("postId", "10"))
                .andExpect(status().isForbidden());
    }

    @Test
    void createDraft_duplicateActiveRequest_returns409() throws Exception {
        grantSubmit();
        when(service.createDraft(anyLong(), anyString()))
                .thenThrow(new MasterDataConflictException("already has an active roster mapping request"));

        mockMvc.perform(post("/api/v1/roster-mapping-requests")
                        .param("postId", "10"))
                .andExpect(status().isConflict());
    }

    @Test
    void createDraft_abolishedPost_returns400() throws Exception {
        grantSubmit();
        when(service.createDraft(anyLong(), anyString()))
                .thenThrow(new BusinessRuleViolationException("ABOLISHED"));

        mockMvc.perform(post("/api/v1/roster-mapping-requests")
                        .param("postId", "10"))
                .andExpect(status().isBadRequest());
    }

    // ================================================================ submit

    @Test
    void submit_withSubmitPermission_returns200() throws Exception {
        grantSubmit();
        when(service.submit(eq(1L), any(), anyString())).thenReturn(submittedResponse());

        mockMvc.perform(post("/api/v1/roster-mapping-requests/1/submit")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(submitDto())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUBMITTED"))
                .andExpect(jsonPath("$.rosterCategory").value("SC"));
    }

    @Test
    void submit_withoutPermission_returns403() throws Exception {
        mockMvc.perform(post("/api/v1/roster-mapping-requests/1/submit")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(submitDto())))
                .andExpect(status().isForbidden());
    }

    @Test
    void submit_missingRequiredFields_returns400() throws Exception {
        grantSubmit();
        // targetPostId is null → @NotNull fails
        RosterMappingSubmitDto invalid = new RosterMappingSubmitDto(
                null, null, null, null, null, null, null, null, null, null);

        mockMvc.perform(post("/api/v1/roster-mapping-requests/1/submit")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(invalid)))
                .andExpect(status().isBadRequest());
    }

    // ================================================================ withdraw

    @Test
    void withdraw_withSubmitPermission_returns200() throws Exception {
        grantSubmit();
        when(service.withdraw(eq(1L), anyString())).thenReturn(
                new RosterMappingRequestResponse(
                        1L, "CR-ROSTER-2026-000001", 10L, "HO-HRD-E3-0001", "HR Officer",
                        null, null, null, null, null, null, null, null, null,
                        PostRosterMappingRequestStatus.WITHDRAWN,
                        null, null, null, null, null,
                        1L, Instant.now(), Instant.now()));

        mockMvc.perform(post("/api/v1/roster-mapping-requests/1/withdraw"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("WITHDRAWN"));
    }

    @Test
    void withdraw_withoutPermission_returns403() throws Exception {
        mockMvc.perform(post("/api/v1/roster-mapping-requests/1/withdraw"))
                .andExpect(status().isForbidden());
    }

    // ================================================================ approve

    @Test
    void approve_withApprovePermission_returns200() throws Exception {
        grantApprove();
        when(service.approve(eq(1L), any(), anyString())).thenReturn(approvedResponse());

        mockMvc.perform(post("/api/v1/roster-mapping-requests/1/approve")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RosterMappingApprovalDto(1L, "Verified"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.reviewedBy").value("checker@jci"));
    }

    @Test
    void approve_withoutPermission_returns403() throws Exception {
        mockMvc.perform(post("/api/v1/roster-mapping-requests/1/approve")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RosterMappingApprovalDto(1L, null))))
                .andExpect(status().isForbidden());
    }

    @Test
    void approve_submitterCannotApproveOwnRequest_returns400() throws Exception {
        grantApprove();
        when(service.approve(anyLong(), any(), anyString()))
                .thenThrow(new BusinessRuleViolationException("Self-approval is not permitted"));

        mockMvc.perform(post("/api/v1/roster-mapping-requests/1/approve")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RosterMappingApprovalDto(1L, null))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void approve_missingExpectedVersion_returns400() throws Exception {
        grantApprove();
        // expectedVersion is @NotNull
        mockMvc.perform(post("/api/v1/roster-mapping-requests/1/approve")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expectedVersion\":null}"))
                .andExpect(status().isBadRequest());
    }

    // ================================================================ reject

    @Test
    void reject_withApprovePermission_returns200() throws Exception {
        grantApprove();
        when(service.reject(eq(1L), any(), anyString())).thenReturn(rejectedResponse());

        mockMvc.perform(post("/api/v1/roster-mapping-requests/1/reject")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RosterMappingApprovalDto(1L, "Incorrect point"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"));
    }

    @Test
    void reject_withoutPermission_returns403() throws Exception {
        mockMvc.perform(post("/api/v1/roster-mapping-requests/1/reject")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RosterMappingApprovalDto(1L, "No"))))
                .andExpect(status().isForbidden());
    }

    @Test
    void reject_submitPermissionCannotReject_returns403() throws Exception {
        // Submit permission does not grant approve endpoint
        grantSubmit();
        mockMvc.perform(post("/api/v1/roster-mapping-requests/1/reject")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RosterMappingApprovalDto(1L, "No"))))
                .andExpect(status().isForbidden());
    }

    // ================================================================ reads — POST_ROSTER_VIEW gate

    @Test
    void getById_withViewPermission_returns200() throws Exception {
        grantView();
        when(service.getRequestById(1L)).thenReturn(draftResponse());

        mockMvc.perform(get("/api/v1/roster-mapping-requests/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1));
    }

    @Test
    void getById_withoutPermission_returns403() throws Exception {
        mockMvc.perform(get("/api/v1/roster-mapping-requests/1"))
                .andExpect(status().isForbidden());
    }

    @Test
    void list_withViewPermission_returns200() throws Exception {
        grantView();
        when(service.listRequests(any(), any()))
                .thenReturn(new PageImpl<>(List.of(draftResponse()), PageRequest.of(0, 20), 1));

        mockMvc.perform(get("/api/v1/roster-mapping-requests"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].requestNumber").value("CR-ROSTER-2026-000001"));
    }

    @Test
    void list_withoutPermission_returns403() throws Exception {
        mockMvc.perform(get("/api/v1/roster-mapping-requests"))
                .andExpect(status().isForbidden());
    }

    @Test
    void getById_unknownRequest_returns404() throws Exception {
        grantView();
        when(service.getRequestById(999L))
                .thenThrow(new MasterDataNotFoundException("RosterMappingRequest", 999L));

        mockMvc.perform(get("/api/v1/roster-mapping-requests/999"))
                .andExpect(status().isNotFound());
    }
}
