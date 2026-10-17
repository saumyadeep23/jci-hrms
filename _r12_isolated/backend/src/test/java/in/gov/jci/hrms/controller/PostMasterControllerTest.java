package in.gov.jci.hrms.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.dto.PostIncumbencyResponse;
import in.gov.jci.hrms.dto.PostInventorySummaryResponse;
import in.gov.jci.hrms.dto.PostMasterRequest;
import in.gov.jci.hrms.dto.PostMasterResponse;
import in.gov.jci.hrms.dto.PostStatusUpdateRequest;
import in.gov.jci.hrms.entity.AssignmentType;
import in.gov.jci.hrms.entity.VacancyStatus;
import in.gov.jci.hrms.exception.MasterDataConflictException;
import in.gov.jci.hrms.exception.MasterDataInUseException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.security.RbacSecurity;
import in.gov.jci.hrms.service.PostIncumbencyService;
import in.gov.jci.hrms.service.PostMasterService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * POST-03: PostMasterController slice tests.
 *
 * Security model:
 *  - GET endpoints require POST_MASTER_VIEW (HO/ALL_JCI scope) — mocked via rbac.hasPostManagementPermission.
 *  - Write endpoints (POST/PUT/PATCH/DELETE) require POST_MASTER_MAINTAIN, which is deliberately
 *    absent from every role's grant list → always 403, enforcing the maker-checker workflow.
 */
@WebMvcTest(PostMasterController.class)
@Import(WebMvcSecuritySliceConfig.class)
@WithMockUser
class PostMasterControllerTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;

    @MockBean private PostMasterService postMasterService;
    @MockBean private PostIncumbencyService postIncumbencyService;

    @MockBean(name = "rbac")
    private RbacSecurity rbac;

    private void grantView() {
        when(rbac.hasPostManagementPermission(any(), eq("POST_MASTER_VIEW"))).thenReturn(true);
    }

    private PostMasterRequest validRequest() {
        return new PostMasterRequest("PC-001", "Chief Engineer", 10L, 20L, null, null, null, null, null, true, true);
    }

    private PostMasterResponse responseFor(Long id, PostMasterRequest request) {
        Instant now = Instant.now();
        return new PostMasterResponse(id, request.postCode(), request.title(),
                request.departmentId(), "Engineering", request.designationId(), "Manager",
                null, null, null, null, null, null, null, null, null, null,
                VacancyStatus.VACANT, request.isBudgeted(), request.active(), now, now,
                null, null, null);
    }

    // ---- write endpoints always 403 (POST_MASTER_MAINTAIN never granted) ----

    @Test
    void create_alwaysReturns403_makerCheckerEnforced() throws Exception {
        mockMvc.perform(post("/api/v1/posts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validRequest())))
                .andExpect(status().isForbidden());
    }

    @Test
    void update_alwaysReturns403_makerCheckerEnforced() throws Exception {
        mockMvc.perform(put("/api/v1/posts/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validRequest())))
                .andExpect(status().isForbidden());
    }

    @Test
    void delete_alwaysReturns403_makerCheckerEnforced() throws Exception {
        mockMvc.perform(delete("/api/v1/posts/1"))
                .andExpect(status().isForbidden());
    }

    @Test
    void updateStatus_alwaysReturns403_makerCheckerEnforced() throws Exception {
        mockMvc.perform(patch("/api/v1/posts/1/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new PostStatusUpdateRequest(VacancyStatus.FROZEN, "Budget freeze"))))
                .andExpect(status().isForbidden());
    }

    @Test
    void assignIncumbency_alwaysReturns403_makerCheckerEnforced() throws Exception {
        mockMvc.perform(post("/api/v1/posts/1/incumbency")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"employeeId\":1,\"assignmentType\":\"SUBSTANTIVE\",\"startDate\":\"2026-01-01\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void relieveIncumbency_alwaysReturns403_makerCheckerEnforced() throws Exception {
        mockMvc.perform(patch("/api/v1/posts/incumbency/1/relieve"))
                .andExpect(status().isForbidden());
    }

    // ---- read endpoints: require POST_MASTER_VIEW ----

    @Test
    void getById_withView_returns200() throws Exception {
        grantView();
        when(postMasterService.getById(1L)).thenReturn(responseFor(1L, validRequest()));

        mockMvc.perform(get("/api/v1/posts/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.postCode").value("PC-001"));
    }

    @Test
    void getById_whenMissing_returns404() throws Exception {
        grantView();
        when(postMasterService.getById(99L)).thenThrow(new MasterDataNotFoundException("Post", 99L));

        mockMvc.perform(get("/api/v1/posts/99"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("Not Found"));
    }

    @Test
    void getById_withoutView_returns403() throws Exception {
        // rbac returns false by default — no grantView()
        mockMvc.perform(get("/api/v1/posts/1"))
                .andExpect(status().isForbidden());
    }

    @Test
    void summary_withView_returnsKpiCounts() throws Exception {
        grantView();
        when(postMasterService.summary()).thenReturn(new PostInventorySummaryResponse(10, 4, 3, 2, 1));

        mockMvc.perform(get("/api/v1/posts/summary"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalSanctioned").value(10))
                .andExpect(jsonPath("$.occupied").value(4));
    }

    @Test
    void list_withView_returnsOk() throws Exception {
        grantView();

        mockMvc.perform(get("/api/v1/posts")
                        .param("departmentId", "10")
                        .param("vacancyStatus", "VACANT")
                        .param("isBudgeted", "true"))
                .andExpect(status().isOk());
    }

    @Test
    void incumbencyHistory_withView_returnsLedger() throws Exception {
        grantView();
        Instant now = Instant.now();
        when(postMasterService.incumbencyHistory(1L)).thenReturn(List.of(
                new PostIncumbencyResponse(1L, 1L, "PC-001", 100L, "0001", AssignmentType.SUBSTANTIVE,
                        LocalDate.of(2024, 1, 15), null, "ORD-1", true, now, now)));

        mockMvc.perform(get("/api/v1/posts/1/incumbency-history"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].employeeCode").value("0001"));
    }

    @Test
    void create_whenCodeAlreadyInUse_returns403_notReached() throws Exception {
        // Service layer never reached — security fires first; conflict only visible to checker via maker-checker flow.
        when(postMasterService.create(any(PostMasterRequest.class)))
                .thenThrow(new MasterDataConflictException("Post code already in use: PC-001"));

        mockMvc.perform(post("/api/v1/posts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validRequest())))
                .andExpect(status().isForbidden());
    }

    // ---- authentication boundary ----

    @Test
    @WithAnonymousUser
    void anyEndpoint_withoutAuthentication_returns401() throws Exception {
        mockMvc.perform(get("/api/v1/posts/1"))
                .andExpect(status().isUnauthorized());
    }
}
