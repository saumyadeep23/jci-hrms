package in.gov.jci.hrms.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.dto.ReconciliationApprovalDto;
import in.gov.jci.hrms.dto.ReconciliationDraftDto;
import in.gov.jci.hrms.dto.ReconciliationHoldSubmitDto;
import in.gov.jci.hrms.dto.ReconciliationRequestResponse;
import in.gov.jci.hrms.entity.ReconciliationRequestStatus;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.MasterDataConflictException;
import in.gov.jci.hrms.security.RbacSecurity;
import in.gov.jci.hrms.service.PostReconciliationService;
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
 * POST-04: PostReconciliationController slice tests.
 *
 * RBAC model — all checks via hasPostManagementPermission (HO/ALL_JCI scope):
 *   Maker   = POST_REQUEST_SUBMIT / POST_REQUEST_WITHDRAW
 *   Checker = POST_REQUEST_APPROVE + POST_FREEZE / POST_UNFREEZE
 *   Reader  = POST_REQUEST_VIEW (AUDITOR, DIRECTOR, CMD — no write)
 */
@WebMvcTest(PostReconciliationController.class)
@Import(WebMvcSecuritySliceConfig.class)
@WithMockUser
class PostReconciliationControllerTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;

    @MockBean private PostReconciliationService service;

    @MockBean(name = "rbac")
    private RbacSecurity rbac;

    // ---- permission helpers ----

    private void grantSubmit() {
        when(rbac.hasPostManagementPermission(any(), eq("POST_REQUEST_SUBMIT"))).thenReturn(true);
    }

    private void grantWithdraw() {
        when(rbac.hasPostManagementPermission(any(), eq("POST_REQUEST_WITHDRAW"))).thenReturn(true);
    }

    private void grantView() {
        when(rbac.hasPostManagementPermission(any(), eq("POST_REQUEST_VIEW"))).thenReturn(true);
    }

    private void grantApprove() {
        when(rbac.hasPostManagementPermission(any(), eq("POST_REQUEST_APPROVE"))).thenReturn(true);
    }

    private void grantFreeze() {
        when(rbac.hasPostManagementPermission(any(), eq("POST_FREEZE"))).thenReturn(true);
    }

    private void grantUnfreeze() {
        when(rbac.hasPostManagementPermission(any(), eq("POST_UNFREEZE"))).thenReturn(true);
    }

    private ReconciliationRequestResponse draftResponse() {
        return new ReconciliationRequestResponse(
                1L, "CR-RECON-2026-000001", 10L, "HO-FIN-E3-0001", "Finance Manager",
                ReconciliationRequestStatus.DRAFT, "UNDER_AUDIT_REVIEW",
                null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null,
                0L, Instant.now(), Instant.now());
    }

    private ReconciliationRequestResponse submittedResponse() {
        return new ReconciliationRequestResponse(
                1L, "CR-RECON-2026-000001", 10L, "HO-FIN-E3-0001", "Finance Manager",
                ReconciliationRequestStatus.SUBMITTED, "UNDER_AUDIT_REVIEW",
                "Discrepancy found", "DOC-001", LocalDate.now(), null, null, null,
                "maker@jci", Instant.now(), null, null, null, null, null, null, null, null,
                1L, Instant.now(), Instant.now());
    }

    private ReconciliationRequestResponse holdApprovedResponse() {
        return new ReconciliationRequestResponse(
                1L, "CR-RECON-2026-000001", 10L, "HO-FIN-E3-0001", "Finance Manager",
                ReconciliationRequestStatus.HOLD_APPROVED, "UNDER_AUDIT_REVIEW",
                "Discrepancy found", "DOC-001", LocalDate.now(), null, null, null,
                "maker@jci", Instant.now(), "checker@jci", Instant.now(), "Approved",
                null, null, null, null, null,
                2L, Instant.now(), Instant.now());
    }

    private ReconciliationRequestResponse clearedResponse() {
        return new ReconciliationRequestResponse(
                1L, "CR-RECON-2026-000001", 10L, "HO-FIN-E3-0001", "Finance Manager",
                ReconciliationRequestStatus.CLEARED, "UNDER_AUDIT_REVIEW",
                "Discrepancy found", "DOC-001", LocalDate.now(),
                "CLEAR-2026-001", LocalDate.now(), null,
                "maker@jci", Instant.now(), "checker@jci", Instant.now(), "Approved",
                "maker@jci", Instant.now(), "checker@jci", Instant.now(), "Cleared",
                4L, Instant.now(), Instant.now());
    }

    // ================================================================ create draft

    @Test
    void createDraft_withSubmitPermission_returns201() throws Exception {
        grantSubmit();
        when(service.createDraft(any(), anyString())).thenReturn(draftResponse());

        mockMvc.perform(post("/api/v1/recon-requests")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ReconciliationDraftDto(10L))))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/v1/recon-requests/1"))
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.requestNumber").value("CR-RECON-2026-000001"));
    }

    @Test
    void createDraft_withoutSubmitPermission_returns403() throws Exception {
        mockMvc.perform(post("/api/v1/recon-requests")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ReconciliationDraftDto(10L))))
                .andExpect(status().isForbidden());
    }

    @Test
    void createDraft_duplicateActiveHold_returns409() throws Exception {
        grantSubmit();
        when(service.createDraft(any(), anyString()))
                .thenThrow(new MasterDataConflictException("already has an active reconciliation hold"));

        mockMvc.perform(post("/api/v1/recon-requests")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ReconciliationDraftDto(10L))))
                .andExpect(status().isConflict());
    }

    // ================================================================ submit hold

    @Test
    void submitHold_withSubmitPermission_returns200() throws Exception {
        grantSubmit();
        when(service.submitHold(anyLong(), any(), anyString())).thenReturn(submittedResponse());

        ReconciliationHoldSubmitDto dto = new ReconciliationHoldSubmitDto(
                "Discrepancy found", "DOC-001", LocalDate.now().plusDays(7));
        mockMvc.perform(post("/api/v1/recon-requests/1/submit-hold")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(dto)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUBMITTED"));
    }

    @Test
    void submitHold_withoutSubmitPermission_returns403() throws Exception {
        mockMvc.perform(post("/api/v1/recon-requests/1/submit-hold")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new ReconciliationHoldSubmitDto("D", "S", LocalDate.now()))))
                .andExpect(status().isForbidden());
    }

    // ================================================================ approve hold (requires APPROVE + FREEZE)

    @Test
    void approveHold_withApproveAndFreezePermission_returns200() throws Exception {
        grantApprove();
        grantFreeze();
        when(service.approveHold(anyLong(), any(), anyString())).thenReturn(holdApprovedResponse());

        mockMvc.perform(post("/api/v1/recon-requests/1/approve-hold")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ReconciliationApprovalDto(1L, "ok"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("HOLD_APPROVED"));
    }

    @Test
    void approveHold_withoutFreezePermission_returns403() throws Exception {
        grantApprove();
        // POST_FREEZE not granted
        mockMvc.perform(post("/api/v1/recon-requests/1/approve-hold")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ReconciliationApprovalDto(1L, "ok"))))
                .andExpect(status().isForbidden());
    }

    @Test
    void approveHold_selfApproval_returns400() throws Exception {
        grantApprove();
        grantFreeze();
        when(service.approveHold(anyLong(), any(), anyString()))
                .thenThrow(new BusinessRuleViolationException("Self-approval is not permitted"));

        mockMvc.perform(post("/api/v1/recon-requests/1/approve-hold")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ReconciliationApprovalDto(1L, "ok"))))
                .andExpect(status().isBadRequest());
    }

    // ================================================================ approve clearance (requires APPROVE + UNFREEZE)

    @Test
    void approveClearance_withApproveAndUnfreezePermission_returns200() throws Exception {
        grantApprove();
        grantUnfreeze();
        when(service.approveClearance(anyLong(), any(), anyString())).thenReturn(clearedResponse());

        mockMvc.perform(post("/api/v1/recon-requests/1/approve-clearance")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ReconciliationApprovalDto(3L, "cleared"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CLEARED"));
    }

    @Test
    void approveClearance_withoutUnfreezePermission_returns403() throws Exception {
        grantApprove();
        // POST_UNFREEZE not granted
        mockMvc.perform(post("/api/v1/recon-requests/1/approve-clearance")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ReconciliationApprovalDto(3L, "ok"))))
                .andExpect(status().isForbidden());
    }

    // ================================================================ withdraw (requires POST_REQUEST_WITHDRAW)

    @Test
    void withdraw_withWithdrawPermission_returns200() throws Exception {
        grantWithdraw();
        when(service.withdraw(anyLong(), anyString())).thenReturn(
                new ReconciliationRequestResponse(
                        1L, "CR-RECON-2026-000001", 10L, "HO-FIN-E3-0001", "Finance Manager",
                        ReconciliationRequestStatus.WITHDRAWN, "UNDER_AUDIT_REVIEW",
                        null, null, null, null, null, null,
                        "maker@jci", Instant.now(), null, null, null, null, null, null, null, null,
                        1L, Instant.now(), Instant.now()));

        mockMvc.perform(post("/api/v1/recon-requests/1/withdraw"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("WITHDRAWN"));
    }

    @Test
    void withdraw_withoutWithdrawPermission_returns403() throws Exception {
        mockMvc.perform(post("/api/v1/recon-requests/1/withdraw"))
                .andExpect(status().isForbidden());
    }

    // ================================================================ read-only (POST_REQUEST_VIEW)

    @Test
    void getById_withViewPermission_returns200() throws Exception {
        grantView();
        when(service.getById(1L)).thenReturn(draftResponse());

        mockMvc.perform(get("/api/v1/recon-requests/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.requestNumber").value("CR-RECON-2026-000001"));
    }

    @Test
    void getById_withoutViewPermission_returns403() throws Exception {
        // No grantView()
        mockMvc.perform(get("/api/v1/recon-requests/1"))
                .andExpect(status().isForbidden());
    }

    // ================================================================ Auditor is read-only: view succeeds, approve fails

    @Test
    void auditor_canView_butCannotApproveHold() throws Exception {
        // Auditor has VIEW but not APPROVE or FREEZE
        grantView();

        // view succeeds
        when(service.getById(1L)).thenReturn(draftResponse());
        mockMvc.perform(get("/api/v1/recon-requests/1"))
                .andExpect(status().isOk());

        // approve-hold fails (no APPROVE+FREEZE)
        mockMvc.perform(post("/api/v1/recon-requests/1/approve-hold")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ReconciliationApprovalDto(0L, "ok"))))
                .andExpect(status().isForbidden());
    }

    // ================================================================ DIRECTOR/CMD: view only

    @Test
    void director_cannotSubmitHold_returns403() throws Exception {
        // DIRECTOR has POST_MASTER_VIEW and POST_REPORT_VIEW, not POST_REQUEST_SUBMIT
        mockMvc.perform(post("/api/v1/recon-requests")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ReconciliationDraftDto(10L))))
                .andExpect(status().isForbidden());
    }
}
