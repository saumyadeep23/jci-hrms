package in.gov.jci.hrms.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.dto.SanctionedStrengthApprovalDto;
import in.gov.jci.hrms.dto.SanctionedStrengthGroupResponse;
import in.gov.jci.hrms.dto.SanctionedStrengthRequestDto;
import in.gov.jci.hrms.dto.SanctionedStrengthRequestResponse;
import in.gov.jci.hrms.entity.Cadre;
import in.gov.jci.hrms.entity.SanctionedGroupRequestStatus;
import in.gov.jci.hrms.entity.SanctionedGroupRequestType;
import in.gov.jci.hrms.entity.SanctionedGroupStatus;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.security.RbacSecurity;
import in.gov.jci.hrms.service.SanctionedStrengthService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(PostSanctionedStrengthController.class)
@Import(WebMvcSecuritySliceConfig.class)
@WithMockUser
class PostSanctionedStrengthControllerTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;

    @MockBean private SanctionedStrengthService service;
    @MockBean(name = "rbac") private RbacSecurity rbac;

    private void grantView() {
        when(rbac.hasPostManagementPermission(any(), eq("POST_ESTABLISHMENT_VIEW"))).thenReturn(true);
    }

    private void grantSubmit() {
        when(rbac.hasPostManagementPermission(any(), eq("POST_ESTABLISHMENT_SUBMIT"))).thenReturn(true);
    }

    private void grantApprove() {
        when(rbac.hasPostManagementPermission(any(), eq("POST_ESTABLISHMENT_APPROVE"))).thenReturn(true);
    }

    private SanctionedStrengthRequestResponse stubRequest() {
        return new SanctionedStrengthRequestResponse(
                1L, "SSRQ-2026-000001", SanctionedGroupRequestType.CREATE_GROUP,
                null, null, "SSG-001", "HR Executive Group",
                Cadre.EXECUTIVE, null, null, null,
                5, LocalDate.of(2026, 4, 1), "ORDER/001", null,
                List.of(), null, null, null, List.of(), List.of(), SanctionedGroupRequestStatus.SUBMITTED,
                "hr_maker", Instant.now(), null, null, null,
                0L, Instant.now());
    }

    @Test
    void listGroups_withoutPermission_returns403() throws Exception {
        mockMvc.perform(get("/api/v1/post-management/sanctioned-strength/groups"))
                .andExpect(status().isForbidden());
    }

    @Test
    void listGroups_withPermission_returnsPage() throws Exception {
        grantView();
        when(service.searchGroups(any(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of()));

        mockMvc.perform(get("/api/v1/post-management/sanctioned-strength/groups"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isArray());
    }

    @Test
    void getGroup_notFound_returns404() throws Exception {
        grantView();
        when(service.getGroupById(99L))
                .thenThrow(new MasterDataNotFoundException("SanctionedScaleGroup", 99L));

        mockMvc.perform(get("/api/v1/post-management/sanctioned-strength/groups/99"))
                .andExpect(status().isNotFound());
    }

    @Test
    void listRequests_withoutPermission_returns403() throws Exception {
        mockMvc.perform(get("/api/v1/post-management/sanctioned-strength/requests"))
                .andExpect(status().isForbidden());
    }

    @Test
    void submit_withoutPermission_returns403() throws Exception {
        SanctionedStrengthRequestDto dto = new SanctionedStrengthRequestDto(
                SanctionedGroupRequestType.CREATE_GROUP, "SSG-T", "Title", Cadre.STAFF,
                null, null, null, 3, LocalDate.now(), "REF", null,
                List.of(), List.of(), null);
        mockMvc.perform(post("/api/v1/post-management/sanctioned-strength/requests")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(dto)))
                .andExpect(status().isForbidden());
    }

    @Test
    void submit_withPermission_returns201() throws Exception {
        grantSubmit();
        when(service.submit(any(), any())).thenReturn(stubRequest());

        SanctionedStrengthRequestDto dto = new SanctionedStrengthRequestDto(
                SanctionedGroupRequestType.CREATE_GROUP, "SSG-T", "Title", Cadre.STAFF,
                null, null, null, 3, LocalDate.now(), "REF", null,
                List.of(), List.of(), null);

        mockMvc.perform(post("/api/v1/post-management/sanctioned-strength/requests")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(dto)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.requestNumber").value("SSRQ-2026-000001"))
                .andExpect(jsonPath("$.status").value("SUBMITTED"));
    }

    @Test
    void approve_withPermission_returnsApprovedRequest() throws Exception {
        grantApprove();
        SanctionedStrengthRequestResponse approved = new SanctionedStrengthRequestResponse(
                1L, "SSRQ-2026-000001", SanctionedGroupRequestType.CREATE_GROUP,
                null, null, "SSG-001", "HR Executive Group",
                Cadre.EXECUTIVE, null, null, null,
                5, LocalDate.of(2026, 4, 1), "ORDER/001", null,
                List.of(), null, null, null, List.of(), List.of(), SanctionedGroupRequestStatus.APPROVED,
                "hr_maker", Instant.now(), "hr_checker", Instant.now(), "LGTM",
                1L, Instant.now());
        when(service.approve(eq(1L), any(), any(), any())).thenReturn(approved);

        mockMvc.perform(post("/api/v1/post-management/sanctioned-strength/requests/1/approve")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new SanctionedStrengthApprovalDto(0L, "LGTM"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"));
    }
}
