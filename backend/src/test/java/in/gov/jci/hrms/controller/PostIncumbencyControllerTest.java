package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.IncumbencyHistoryResponse;
import in.gov.jci.hrms.entity.AssignmentType;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.security.RbacSecurity;
import in.gov.jci.hrms.service.PostMovementService;
import org.junit.jupiter.api.BeforeEach;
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
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * POST-07: Tests for PostIncumbencyController (/api/v1/post-incumbency).
 * Requires POST_MOVEMENT_VIEW permission (scope-guarded via @rbac.hasPostManagementPermission).
 */
@WebMvcTest(PostIncumbencyController.class)
@Import(WebMvcSecuritySliceConfig.class)
@WithMockUser(roles = "HR_ADMIN")
class PostIncumbencyControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private PostMovementService postMovementService;

    @MockBean(name = "rbac")
    private RbacSecurity rbac;

    @BeforeEach
    void permitViewByDefault() {
        lenient().when(rbac.hasPostManagementPermission(any(), eq("POST_MOVEMENT_VIEW"))).thenReturn(true);
    }

    private IncumbencyHistoryResponse sampleRecord(Long id, Long postId, Long employeeId) {
        return new IncumbencyHistoryResponse(
                id, postId, "PC-001", "Senior Officer",
                employeeId, "EMP-001", "Test Employee",
                AssignmentType.SUBSTANTIVE,
                LocalDate.of(2025, 1, 1), null,
                "ORD/2025/001", null, true, Instant.now()
        );
    }

    // ── GET /by-post/{postId} ─────────────────────────────────────────────────

    @Test
    void byPost_withPermission_returns200AndList() throws Exception {
        when(postMovementService.getIncumbencyByPost(10L))
                .thenReturn(List.of(sampleRecord(1L, 10L, 20L)));

        mockMvc.perform(get("/api/v1/post-incumbency/by-post/10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].postId").value(10))
                .andExpect(jsonPath("$[0].assignmentType").value("SUBSTANTIVE"));
    }

    @Test
    void byPost_emptyResult_returns200AndEmptyList() throws Exception {
        when(postMovementService.getIncumbencyByPost(99L)).thenReturn(List.of());

        mockMvc.perform(get("/api/v1/post-incumbency/by-post/99"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isEmpty());
    }

    @Test
    void byPost_unknownPost_returns404() throws Exception {
        when(postMovementService.getIncumbencyByPost(999L))
                .thenThrow(new MasterDataNotFoundException("Post", 999L));

        mockMvc.perform(get("/api/v1/post-incumbency/by-post/999"))
                .andExpect(status().isNotFound());
    }

    @Test
    void byPost_withoutPermission_returns403() throws Exception {
        when(rbac.hasPostManagementPermission(any(), eq("POST_MOVEMENT_VIEW"))).thenReturn(false);

        mockMvc.perform(get("/api/v1/post-incumbency/by-post/10"))
                .andExpect(status().isForbidden());
    }

    // ── GET /by-employee/{employeeId} ─────────────────────────────────────────

    @Test
    void byEmployee_withPermission_returns200AndList() throws Exception {
        when(postMovementService.getIncumbencyByEmployee(20L))
                .thenReturn(List.of(sampleRecord(1L, 10L, 20L)));

        mockMvc.perform(get("/api/v1/post-incumbency/by-employee/20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].employeeId").value(20));
    }

    @Test
    void byEmployee_emptyResult_returns200AndEmptyList() throws Exception {
        when(postMovementService.getIncumbencyByEmployee(99L)).thenReturn(List.of());

        mockMvc.perform(get("/api/v1/post-incumbency/by-employee/99"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isEmpty());
    }

    @Test
    void byEmployee_withoutPermission_returns403() throws Exception {
        when(rbac.hasPostManagementPermission(any(), eq("POST_MOVEMENT_VIEW"))).thenReturn(false);

        mockMvc.perform(get("/api/v1/post-incumbency/by-employee/20"))
                .andExpect(status().isForbidden());
    }

    // ── Authentication ────────────────────────────────────────────────────────

    @Test
    @WithAnonymousUser
    void byPost_withoutAuthentication_returns401() throws Exception {
        mockMvc.perform(get("/api/v1/post-incumbency/by-post/10"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @WithAnonymousUser
    void byEmployee_withoutAuthentication_returns401() throws Exception {
        mockMvc.perform(get("/api/v1/post-incumbency/by-employee/20"))
                .andExpect(status().isUnauthorized());
    }
}
