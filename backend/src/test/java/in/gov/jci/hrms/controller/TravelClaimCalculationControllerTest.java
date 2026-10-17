package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.TravelClaimCalculationResponse;
import in.gov.jci.hrms.dto.TravelClaimComponentTotals;
import in.gov.jci.hrms.security.RbacSecurity;
import in.gov.jci.hrms.service.TravelClaimCalculationService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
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
 * RBAC wiring for TA2's read-only calculation endpoints: the claimant's own preview is
 * ownership-scoped via the existing TRAVEL_CLAIM_SUBMIT permission; the HR Bill path is
 * role-scoped via the new TRAVEL_CLAIM_CALCULATION_VIEW permission. No sanction/financial action
 * exists on this controller, so there is nothing else to authorize.
 */
@WebMvcTest(TravelClaimCalculationController.class)
@Import(WebMvcSecuritySliceConfig.class)
@WithMockUser
class TravelClaimCalculationControllerTest {

    @Autowired private MockMvc mockMvc;

    @MockBean private TravelClaimCalculationService calculationService;
    @MockBean(name = "rbac") private RbacSecurity rbac;

    private TravelClaimCalculationResponse response() {
        return new TravelClaimCalculationResponse(1L, 10L, 1, null, null, null,
                List.of(), List.of(), List.of(), List.of(), List.of(),
                new TravelClaimComponentTotals(null, null, null, null, null, null),
                false, false, false, false, List.of(), Instant.now(), "EMP-001");
    }

    @Test
    void calculate_withoutOwnershipPermission_isForbidden() throws Exception {
        when(rbac.hasPermissionInScopeByEmployeeCode(any(), eq("TRAVEL_CLAIM_SUBMIT"), eq("EMP-001"))).thenReturn(false);

        mockMvc.perform(post("/api/v1/travel-claims/portal/employee/EMP-001/claims/10/calculation"))
                .andExpect(status().isForbidden());
    }

    @Test
    void calculate_withOwnershipPermission_returnsOk() throws Exception {
        when(rbac.hasPermissionInScopeByEmployeeCode(any(), eq("TRAVEL_CLAIM_SUBMIT"), eq("EMP-001"))).thenReturn(true);
        when(calculationService.calculateAndSnapshot(eq(10L), eq("EMP-001"), any())).thenReturn(response());

        mockMvc.perform(post("/api/v1/travel-claims/portal/employee/EMP-001/claims/10/calculation"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.claimId").value(10));
    }

    @Test
    void history_withoutOwnershipPermission_isForbidden() throws Exception {
        when(rbac.hasPermissionInScopeByEmployeeCode(any(), eq("TRAVEL_CLAIM_SUBMIT"), eq("EMP-001"))).thenReturn(false);

        mockMvc.perform(get("/api/v1/travel-claims/portal/employee/EMP-001/claims/10/calculation/history"))
                .andExpect(status().isForbidden());
    }

    @Test
    void hrHistory_withoutCalculationViewPermission_isForbidden() throws Exception {
        when(rbac.hasPermission(any(), eq("TRAVEL_CLAIM_CALCULATION_VIEW"))).thenReturn(false);

        mockMvc.perform(get("/api/v1/travel-claims/hr/employees/EMP-001/claims/10/calculation/history"))
                .andExpect(status().isForbidden());
    }

    @Test
    void hrHistory_withCalculationViewPermission_returnsOk_evenForAnotherEmployee() throws Exception {
        when(rbac.hasPermission(any(), eq("TRAVEL_CLAIM_CALCULATION_VIEW"))).thenReturn(true);
        when(calculationService.history(eq(10L), eq("EMP-999"))).thenReturn(List.of(response()));

        mockMvc.perform(get("/api/v1/travel-claims/hr/employees/EMP-999/claims/10/calculation/history"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].claimId").value(10));
    }
}
