package in.gov.jci.hrms.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.dto.BasicPayGenerateOrderRequest;
import in.gov.jci.hrms.dto.BasicPayIncrementBatchSubmitRequest;
import in.gov.jci.hrms.dto.BasicPayIncrementBatchSummary;
import in.gov.jci.hrms.entity.BasicPayBatchOperationStatus;
import in.gov.jci.hrms.security.RbacSecurity;
import in.gov.jci.hrms.service.BasicPayManagementService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Security model: BASIC_PAY_VIEW (register/history - reaches HR_ADMIN_BILL) and
 * BASIC_PAY_BATCH_MANAGE (batch run/history/order generation - HR_ADMIN/HR_ADMIN_PERS only),
 * both evaluated at HO/ALL_JCI scope via rbac.hasPostManagementPermission (mocked here, same
 * pattern as PostMasterControllerTest).
 */
@WebMvcTest(BasicPayManagementController.class)
@Import(WebMvcSecuritySliceConfig.class)
@WithMockUser
class BasicPayManagementControllerTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;

    @MockBean private BasicPayManagementService service;
    @MockBean(name = "rbac") private RbacSecurity rbac;

    @Test
    void register_withoutViewPermission_isForbidden() throws Exception {
        mockMvc.perform(get("/api/v1/basic-pay/register")).andExpect(status().isForbidden());
    }

    @Test
    void register_withViewPermission_returnsOk() throws Exception {
        when(rbac.hasPostManagementPermission(any(), eq("BASIC_PAY_VIEW"))).thenReturn(true);
        when(service.register(any(), any(), any(), any()))
                .thenReturn(org.springframework.data.domain.Page.empty());

        mockMvc.perform(get("/api/v1/basic-pay/register")).andExpect(status().isOk());
    }

    @Test
    void eligible_withOnlyViewPermission_isForbidden() throws Exception {
        when(rbac.hasPostManagementPermission(any(), eq("BASIC_PAY_VIEW"))).thenReturn(true);
        when(rbac.hasPostManagementPermission(any(), eq("BASIC_PAY_BATCH_MANAGE"))).thenReturn(false);

        mockMvc.perform(get("/api/v1/basic-pay/increment-batches/eligible")
                        .param("incrementMonth", "9").param("incrementYear", "2026"))
                .andExpect(status().isForbidden());
    }

    @Test
    void submitBatch_withBatchManagePermission_returnsOk() throws Exception {
        when(rbac.hasPostManagementPermission(any(), eq("BASIC_PAY_BATCH_MANAGE"))).thenReturn(true);
        when(service.submitBatch(any(), any())).thenReturn(summary());

        mockMvc.perform(post("/api/v1/basic-pay/increment-batches")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new BasicPayIncrementBatchSubmitRequest(9, 2026, List.of(1L)))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.batchNumber").value("INC-2026-09-000001"));
    }

    @Test
    void generateOrder_withBatchManagePermission_returnsOk() throws Exception {
        when(rbac.hasPostManagementPermission(any(), eq("BASIC_PAY_BATCH_MANAGE"))).thenReturn(true);
        when(service.generateOrder(eq(1L), any())).thenReturn(summary());

        mockMvc.perform(post("/api/v1/basic-pay/increment-batches/1/generate-order")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new BasicPayGenerateOrderRequest("HR/INC/2026/001"))))
                .andExpect(status().isOk());
    }

    private BasicPayIncrementBatchSummary summary() {
        return new BasicPayIncrementBatchSummary(1L, "INC-2026-09-000001", 9, 2026, Instant.now(), "Test Employee", "Officer",
                1, 0, null, BasicPayBatchOperationStatus.COMPLETED, BasicPayBatchOperationStatus.COMPLETED,
                BasicPayBatchOperationStatus.COMPLETED, BasicPayBatchOperationStatus.WAITING);
    }
}
