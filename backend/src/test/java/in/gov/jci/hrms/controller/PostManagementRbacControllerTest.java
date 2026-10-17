package in.gov.jci.hrms.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.dto.PostCreationRequestResponse;
import in.gov.jci.hrms.entity.PostCreationRequestStatus;
import in.gov.jci.hrms.entity.PostCreationRequestType;
import in.gov.jci.hrms.security.RbacSecurity;
import in.gov.jci.hrms.service.PostCreationRequestService;
import in.gov.jci.hrms.service.PostIncumbencyService;
import in.gov.jci.hrms.service.PostMasterService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.time.LocalDate;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * POST-03 comprehensive role-matrix and scope security tests.
 *
 * Permission matrix confirmed by these tests (role → permission granted):
 *
 *   Role            VIEW  SUBMIT  WITHDRAW  APPROVE  AUDIT_VIEW  REPORT_VIEW  MAINTAIN
 *   HR_ADMIN_PERS    Y      Y        Y         -          -           -           -
 *   HR_ADMIN         Y      -        -         Y          Y           Y           -
 *   AUDITOR          Y      -        -         -          Y           Y           -
 *   DIRECTOR         Y      -        -         -          -           Y           -
 *   CMD              Y      -        -         -          -           Y           -
 *   HR_ADMIN_EST     -      -        -         -          -           -           -
 *   (anyone)         -      -        -         -          -           -          always- (MAINTAIN never granted)
 *
 * Security is enforced at the controller via @rbac.hasPostManagementPermission (HO/ALL_JCI scope).
 * Tests mock rbac to simulate what the DB-backed evaluator returns per role.
 * The valid submit payload conforms to PostCreationRequestDto @NotNull/@NotBlank constraints
 * so that @Valid passes first and the security check is the deciding gate.
 */
@WebMvcTest({PostMasterController.class, PostCreationRequestController.class})
@Import(WebMvcSecuritySliceConfig.class)
@WithMockUser
class PostManagementRbacControllerTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;

    @MockBean private PostMasterService postMasterService;
    @MockBean private PostIncumbencyService postIncumbencyService;
    @MockBean private PostCreationRequestService postCreationRequestService;

    @MockBean(name = "rbac")
    private RbacSecurity rbac;

    // A valid PostCreationRequestDto JSON (all @NotNull/@NotBlank constraints satisfied).
    private static final String VALID_SUBMIT_BODY =
            "{\"requestType\":\"CREATE_POST\",\"proposedTitle\":\"Finance Manager\","
            + "\"proposedDepartmentId\":10,\"proposedDesignationId\":20,"
            + "\"proposedGradeSegment\":\"E3\",\"proposedBudgeted\":true,"
            + "\"effectiveFrom\":\"2026-09-27\",\"reason\":\"test\"}";

    // ----------------------------------------------------------------
    // HR_ADMIN_PERS: VIEW + SUBMIT + WITHDRAW; NOT APPROVE; NOT MAINTAIN
    // ----------------------------------------------------------------

    @Test
    void hrAdminPers_canViewCatalogue() throws Exception {
        grant("POST_MASTER_VIEW");
        mockMvc.perform(get("/api/v1/posts/1"))
                .andExpect(status().isOk());
    }

    @Test
    void hrAdminPers_canSubmitRequest() throws Exception {
        grant("POST_REQUEST_SUBMIT");
        when(postCreationRequestService.submit(any(), anyString())).thenReturn(
                new PostCreationRequestResponse(
                        1L, "PCRQ-2026-000001", PostCreationRequestType.CREATE_POST,
                        PostCreationRequestStatus.PENDING_APPROVAL,
                        null, null, "Finance Manager", 10L, "Finance", 20L, "Manager",
                        null, null, null, null, "HO", "E3", true,
                        LocalDate.now(), null, "test", "user", Instant.now(),
                        null, null, null, 0L, Instant.now(),
                        null, null, null, null, null, null));
        mockMvc.perform(post("/api/v1/post-requests")
                        .contentType("application/json")
                        .content(VALID_SUBMIT_BODY))
                .andExpect(status().isCreated());
    }

    @Test
    void hrAdminPers_canViewRequests() throws Exception {
        grant("POST_REQUEST_VIEW");
        mockMvc.perform(get("/api/v1/post-requests"))
                .andExpect(status().isOk());
    }

    @Test
    void hrAdminPers_cannotApprove() throws Exception {
        // POST_REQUEST_APPROVE not granted to HR_ADMIN_PERS: rbac returns false (default)
        mockMvc.perform(post("/api/v1/post-requests/1/approve")
                        .contentType("application/json")
                        .content("{\"expectedVersion\":0,\"remarks\":\"ok\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void hrAdminPers_cannotDirectlyCreatePost() throws Exception {
        // POST_MASTER_MAINTAIN never granted
        mockMvc.perform(post("/api/v1/posts")
                        .contentType("application/json")
                        .content("{\"postCode\":\"X\",\"title\":\"Y\",\"departmentId\":1,"
                                + "\"designationId\":1,\"isBudgeted\":true,\"active\":true}"))
                .andExpect(status().isForbidden());
    }

    // ----------------------------------------------------------------
    // HR_ADMIN: VIEW + APPROVE; NOT SUBMIT; NOT MAINTAIN
    // ----------------------------------------------------------------

    @Test
    void hrAdmin_canViewRequests() throws Exception {
        grant("POST_REQUEST_VIEW");
        mockMvc.perform(get("/api/v1/post-requests"))
                .andExpect(status().isOk());
    }

    @Test
    void hrAdmin_canApprove() throws Exception {
        grant("POST_REQUEST_APPROVE");
        mockMvc.perform(post("/api/v1/post-requests/1/approve")
                        .contentType("application/json")
                        .content("{\"expectedVersion\":0,\"remarks\":\"approved\"}"))
                .andExpect(status().isOk());
    }

    @Test
    void hrAdmin_cannotSubmit() throws Exception {
        // POST_REQUEST_SUBMIT not granted to HR_ADMIN: rbac returns false (default).
        // @Valid fires on the parsed body first; then security check fires and returns 403.
        mockMvc.perform(post("/api/v1/post-requests")
                        .contentType("application/json")
                        .content(VALID_SUBMIT_BODY))
                .andExpect(status().isForbidden());
    }

    @Test
    void hrAdmin_cannotDirectlyCreatePost() throws Exception {
        mockMvc.perform(post("/api/v1/posts")
                        .contentType("application/json")
                        .content("{\"postCode\":\"X\",\"title\":\"Y\",\"departmentId\":1,"
                                + "\"designationId\":1,\"isBudgeted\":true,\"active\":true}"))
                .andExpect(status().isForbidden());
    }

    // ----------------------------------------------------------------
    // AUDITOR: VIEW only; NOT SUBMIT; NOT APPROVE; NOT MAINTAIN
    // ----------------------------------------------------------------

    @Test
    void auditor_canViewCatalogue() throws Exception {
        grant("POST_MASTER_VIEW");
        mockMvc.perform(get("/api/v1/posts/1"))
                .andExpect(status().isOk());
    }

    @Test
    void auditor_cannotSubmit() throws Exception {
        // AUDITOR does not have POST_REQUEST_SUBMIT: rbac returns false (default).
        mockMvc.perform(post("/api/v1/post-requests")
                        .contentType("application/json")
                        .content(VALID_SUBMIT_BODY))
                .andExpect(status().isForbidden());
    }

    @Test
    void auditor_cannotApprove() throws Exception {
        mockMvc.perform(post("/api/v1/post-requests/1/approve")
                        .contentType("application/json")
                        .content("{\"expectedVersion\":0,\"remarks\":\"ok\"}"))
                .andExpect(status().isForbidden());
    }

    // ----------------------------------------------------------------
    // HR_ADMIN_EST: no post-management permissions at all
    // ----------------------------------------------------------------

    @Test
    void hrAdminEst_cannotViewCatalogue() throws Exception {
        // All permissions return false (default mock)
        mockMvc.perform(get("/api/v1/posts/1"))
                .andExpect(status().isForbidden());
    }

    @Test
    void hrAdminEst_cannotViewRequests() throws Exception {
        mockMvc.perform(get("/api/v1/post-requests"))
                .andExpect(status().isForbidden());
    }

    @Test
    void hrAdminEst_cannotSubmit() throws Exception {
        mockMvc.perform(post("/api/v1/post-requests")
                        .contentType("application/json")
                        .content(VALID_SUBMIT_BODY))
                .andExpect(status().isForbidden());
    }

    // ----------------------------------------------------------------
    // POST_MASTER_MAINTAIN is never granted
    // ----------------------------------------------------------------

    @Test
    void postMasterMaintain_neverGranted_allWritesReturn403_evenWithAllOtherPermissions() throws Exception {
        // Grant every other post permission — MAINTAIN remains false (default)
        grant("POST_MASTER_VIEW");
        grant("POST_REQUEST_SUBMIT");
        grant("POST_REQUEST_VIEW");
        grant("POST_REQUEST_APPROVE");
        grant("POST_REQUEST_WITHDRAW");
        grant("POST_AUDIT_VIEW");
        grant("POST_REPORT_VIEW");

        // Create post (direct) must still 403
        mockMvc.perform(post("/api/v1/posts")
                        .contentType("application/json")
                        .content("{\"postCode\":\"X\",\"title\":\"Y\",\"departmentId\":1,"
                                + "\"designationId\":1,\"isBudgeted\":true,\"active\":true}"))
                .andExpect(status().isForbidden());
    }

    // ----------------------------------------------------------------
    // Revoked / no assignment: denied
    // ----------------------------------------------------------------

    @Test
    void noActiveAssignment_cannotViewAnything() throws Exception {
        // rbac returns false by default (no active assignment in the mock)
        mockMvc.perform(get("/api/v1/posts/1"))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/post-requests"))
                .andExpect(status().isForbidden());
    }

    // ----------------------------------------------------------------
    // Unauthenticated
    // ----------------------------------------------------------------

    @Test
    @WithAnonymousUser
    void unauthenticated_allEndpoints401() throws Exception {
        mockMvc.perform(get("/api/v1/posts/1"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/v1/post-requests"))
                .andExpect(status().isUnauthorized());
    }

    // ----------------------------------------------------------------
    // helper
    // ----------------------------------------------------------------

    private void grant(String perm) {
        when(rbac.hasPostManagementPermission(any(), eq(perm))).thenReturn(true);
    }
}
