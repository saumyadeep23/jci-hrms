package in.gov.jci.hrms.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.dto.MovementApprovalDto;
import in.gov.jci.hrms.dto.MovementRequestResponse;
import in.gov.jci.hrms.dto.MovementSubmitDto;
import in.gov.jci.hrms.entity.PostMovementRequestStatus;
import in.gov.jci.hrms.entity.PostMovementType;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.MasterDataConflictException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.security.RbacSecurity;
import in.gov.jci.hrms.service.PostMovementService;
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
 * POST-07: PostMovementController slice tests.
 *
 * RBAC model:
 *   Maker   = POST_MOVEMENT_SUBMIT
 *   Checker = POST_MOVEMENT_APPROVE
 *   Reader  = POST_MOVEMENT_VIEW
 *   HR_ADMIN_EST / HR_MAKER_EST: no access
 */
@WebMvcTest(PostMovementController.class)
@Import(WebMvcSecuritySliceConfig.class)
@WithMockUser
class PostMovementControllerTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;

    @MockBean private PostMovementService service;
    @MockBean(name = "rbac") private RbacSecurity rbac;

    // ---- permission helpers ----

    private void grantSubmit() {
        when(rbac.hasPostManagementPermission(any(), eq("POST_MOVEMENT_SUBMIT"))).thenReturn(true);
    }

    private void grantApprove() {
        when(rbac.hasPostManagementPermission(any(), eq("POST_MOVEMENT_APPROVE"))).thenReturn(true);
    }

    private void grantView() {
        when(rbac.hasPostManagementPermission(any(), eq("POST_MOVEMENT_VIEW"))).thenReturn(true);
    }

    // ---- response factory ----

    private MovementRequestResponse draftResponse() {
        return new MovementRequestResponse(
                1L, "CR-MVT-2026-000001", PostMovementType.JOINING_POSTING,
                PostMovementRequestStatus.DRAFT,
                10L, "EMP001", "Test Employee",
                null, null, null,
                20L, "PC-20", "Test Post",
                LocalDate.now().plusMonths(1), null, null, null, null,
                null, null, null, null, null,
                0L, Instant.now(), Instant.now());
    }

    private MovementRequestResponse submittedResponse() {
        return new MovementRequestResponse(
                1L, "CR-MVT-2026-000001", PostMovementType.JOINING_POSTING,
                PostMovementRequestStatus.SUBMITTED,
                10L, "EMP001", "Test Employee",
                null, null, null,
                20L, "PC-20", "Test Post",
                LocalDate.now().plusMonths(1), "ORD/2026/01", LocalDate.now().minusDays(1), "Join", null,
                "maker", Instant.now(), null, null, null,
                1L, Instant.now(), Instant.now());
    }

    private MovementRequestResponse approvedResponse() {
        return new MovementRequestResponse(
                1L, "CR-MVT-2026-000001", PostMovementType.JOINING_POSTING,
                PostMovementRequestStatus.APPROVED,
                10L, "EMP001", "Test Employee",
                null, null, null,
                20L, "PC-20", "Test Post",
                LocalDate.now().plusMonths(1), "ORD/2026/01", LocalDate.now().minusDays(1), "Join", null,
                "maker", Instant.now(), "checker", Instant.now(), "Approved",
                2L, Instant.now(), Instant.now());
    }

    private MovementRequestResponse effectiveResponse() {
        return new MovementRequestResponse(
                1L, "CR-MVT-2026-000001", PostMovementType.JOINING_POSTING,
                PostMovementRequestStatus.EFFECTIVE,
                10L, "EMP001", "Test Employee",
                null, null, null,
                20L, "PC-20", "Test Post",
                LocalDate.now().minusDays(1), "ORD/2026/01", LocalDate.now().minusDays(2), "Join", null,
                "maker", Instant.now(), "checker", Instant.now(), "Approved",
                2L, Instant.now(), Instant.now());
    }

    private MovementSubmitDto validSubmitDto() {
        return new MovementSubmitDto(
                PostMovementType.JOINING_POSTING, 10L, null, 20L,
                LocalDate.now().plusMonths(1), "ORD/2026/01", LocalDate.now().minusDays(1), "Join", null);
    }

    // ================================================================ createDraft

    @Test
    void createDraft_withSubmitPermission_returns201() throws Exception {
        grantSubmit();
        when(service.createDraft(any(), anyLong(), isNull(), anyLong(), anyString()))
                .thenReturn(draftResponse());

        mockMvc.perform(post("/api/v1/movement-requests")
                        .param("movementType", "JOINING_POSTING")
                        .param("employeeId", "10")
                        .param("destinationPostId", "20"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/v1/movement-requests/1"))
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.requestNumber").value("CR-MVT-2026-000001"));
    }

    @Test
    void createDraft_withoutPermission_returns403() throws Exception {
        mockMvc.perform(post("/api/v1/movement-requests")
                        .param("movementType", "JOINING_POSTING")
                        .param("employeeId", "10")
                        .param("destinationPostId", "20"))
                .andExpect(status().isForbidden());
    }

    @Test
    void createDraft_abolishedPost_returns400() throws Exception {
        grantSubmit();
        when(service.createDraft(any(), anyLong(), any(), anyLong(), anyString()))
                .thenThrow(new BusinessRuleViolationException("ABOLISHED"));

        mockMvc.perform(post("/api/v1/movement-requests")
                        .param("movementType", "JOINING_POSTING")
                        .param("employeeId", "10")
                        .param("destinationPostId", "20"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void createDraft_duplicateActiveRequest_returns409() throws Exception {
        grantSubmit();
        when(service.createDraft(any(), anyLong(), any(), anyLong(), anyString()))
                .thenThrow(new MasterDataConflictException("already has an active movement request"));

        mockMvc.perform(post("/api/v1/movement-requests")
                        .param("movementType", "JOINING_POSTING")
                        .param("employeeId", "10")
                        .param("destinationPostId", "20"))
                .andExpect(status().isConflict());
    }

    // ================================================================ submit

    @Test
    void submit_withSubmitPermission_returns200() throws Exception {
        grantSubmit();
        when(service.submit(eq(1L), any(), anyString())).thenReturn(submittedResponse());

        mockMvc.perform(post("/api/v1/movement-requests/1/submit")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validSubmitDto())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUBMITTED"))
                .andExpect(jsonPath("$.movementType").value("JOINING_POSTING"));
    }

    @Test
    void submit_withoutPermission_returns403() throws Exception {
        mockMvc.perform(post("/api/v1/movement-requests/1/submit")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validSubmitDto())))
                .andExpect(status().isForbidden());
    }

    @Test
    void submit_missingRequiredFields_returns400() throws Exception {
        grantSubmit();
        MovementSubmitDto invalid = new MovementSubmitDto(null, null, null, null, null, null, null, null, null);

        mockMvc.perform(post("/api/v1/movement-requests/1/submit")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(invalid)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void submit_frozenDestination_returns400() throws Exception {
        grantSubmit();
        when(service.submit(anyLong(), any(), anyString()))
                .thenThrow(new BusinessRuleViolationException("not eligible (FROZEN)"));

        mockMvc.perform(post("/api/v1/movement-requests/1/submit")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validSubmitDto())))
                .andExpect(status().isBadRequest());
    }

    // ================================================================ withdraw

    @Test
    void withdraw_withSubmitPermission_returns200() throws Exception {
        grantSubmit();
        when(service.withdraw(eq(1L), anyString())).thenReturn(
                new MovementRequestResponse(1L, "CR-MVT-2026-000001", PostMovementType.JOINING_POSTING,
                        PostMovementRequestStatus.WITHDRAWN,
                        10L, "EMP001", "Test Employee",
                        null, null, null, 20L, "PC-20", "Test Post",
                        null, null, null, null, null,
                        null, null, null, null, null,
                        1L, Instant.now(), Instant.now()));

        mockMvc.perform(post("/api/v1/movement-requests/1/withdraw"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("WITHDRAWN"));
    }

    @Test
    void withdraw_withoutPermission_returns403() throws Exception {
        mockMvc.perform(post("/api/v1/movement-requests/1/withdraw"))
                .andExpect(status().isForbidden());
    }

    // ================================================================ approve

    @Test
    void approve_withApprovePermission_returns200() throws Exception {
        grantApprove();
        when(service.approve(eq(1L), any(), anyString())).thenReturn(effectiveResponse());

        mockMvc.perform(post("/api/v1/movement-requests/1/approve")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new MovementApprovalDto(1L, "Approved"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("EFFECTIVE"));
    }

    @Test
    void approve_withoutPermission_returns403() throws Exception {
        mockMvc.perform(post("/api/v1/movement-requests/1/approve")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new MovementApprovalDto(1L, null))))
                .andExpect(status().isForbidden());
    }

    @Test
    void approve_selfApproval_returns400() throws Exception {
        grantApprove();
        when(service.approve(anyLong(), any(), anyString()))
                .thenThrow(new BusinessRuleViolationException("Self-approval is not permitted"));

        mockMvc.perform(post("/api/v1/movement-requests/1/approve")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new MovementApprovalDto(1L, null))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void approve_submitPermissionCannotApprove_returns403() throws Exception {
        grantSubmit();
        mockMvc.perform(post("/api/v1/movement-requests/1/approve")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new MovementApprovalDto(1L, null))))
                .andExpect(status().isForbidden());
    }

    // ================================================================ reject

    @Test
    void reject_withApprovePermission_returns200() throws Exception {
        grantApprove();
        when(service.reject(eq(1L), any(), anyString())).thenReturn(
                new MovementRequestResponse(1L, "CR-MVT-2026-000001", PostMovementType.JOINING_POSTING,
                        PostMovementRequestStatus.REJECTED,
                        10L, "EMP001", "Test Employee",
                        null, null, null, 20L, "PC-20", "Test Post",
                        null, null, null, null, null,
                        "maker", Instant.now(), "checker", Instant.now(), "Rejected",
                        2L, Instant.now(), Instant.now()));

        mockMvc.perform(post("/api/v1/movement-requests/1/reject")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new MovementApprovalDto(1L, "Reason"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"));
    }

    @Test
    void reject_withoutPermission_returns403() throws Exception {
        mockMvc.perform(post("/api/v1/movement-requests/1/reject")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new MovementApprovalDto(1L, "No"))))
                .andExpect(status().isForbidden());
    }

    // ================================================================ cancel

    @Test
    void cancel_withApprovePermission_returns200() throws Exception {
        grantApprove();
        when(service.cancel(eq(1L), any(), anyString())).thenReturn(
                new MovementRequestResponse(1L, "CR-MVT-2026-000001", PostMovementType.JOINING_POSTING,
                        PostMovementRequestStatus.CANCELLED,
                        10L, "EMP001", "Test Employee",
                        null, null, null, 20L, "PC-20", "Test Post",
                        null, null, null, null, null,
                        "maker", Instant.now(), "checker", Instant.now(), "Cancelled",
                        2L, Instant.now(), Instant.now()));

        mockMvc.perform(post("/api/v1/movement-requests/1/cancel"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
    }

    // ================================================================ activate

    @Test
    void activate_withApprovePermission_returns200() throws Exception {
        grantApprove();
        when(service.activate(eq(1L), anyString())).thenReturn(effectiveResponse());

        mockMvc.perform(post("/api/v1/movement-requests/1/activate"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("EFFECTIVE"));
    }

    // ================================================================ reads

    @Test
    void getById_withViewPermission_returns200() throws Exception {
        grantView();
        when(service.getById(1L)).thenReturn(draftResponse());

        mockMvc.perform(get("/api/v1/movement-requests/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1));
    }

    @Test
    void getById_withoutPermission_returns403() throws Exception {
        mockMvc.perform(get("/api/v1/movement-requests/1"))
                .andExpect(status().isForbidden());
    }

    @Test
    void list_withViewPermission_returns200() throws Exception {
        grantView();
        when(service.listRequests(any(), any()))
                .thenReturn(new PageImpl<>(List.of(draftResponse()), PageRequest.of(0, 20), 1));

        mockMvc.perform(get("/api/v1/movement-requests"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].requestNumber").value("CR-MVT-2026-000001"));
    }

    @Test
    void getById_unknownRequest_returns404() throws Exception {
        grantView();
        when(service.getById(999L))
                .thenThrow(new MasterDataNotFoundException("MovementRequest", 999L));

        mockMvc.perform(get("/api/v1/movement-requests/999"))
                .andExpect(status().isNotFound());
    }
}
