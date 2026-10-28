package in.gov.jci.hrms.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.dto.CeaClaimBillPassRequest;
import in.gov.jci.hrms.dto.CeaClaimRejectRequest;
import in.gov.jci.hrms.dto.CeaClaimResponse;
import in.gov.jci.hrms.dto.CeaClaimSubmitRequest;
import in.gov.jci.hrms.dto.CeaClaimVerifyRequest;
import in.gov.jci.hrms.entity.CeaClaimStatus;
import in.gov.jci.hrms.entity.CeaClaimType;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.security.RbacSecurity;
import in.gov.jci.hrms.security.ClaimAuthorization;
import in.gov.jci.hrms.service.CeaClaimService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(CeaClaimController.class)
@Import(WebMvcSecuritySliceConfig.class)
class CeaClaimControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockBean
    private CeaClaimService ceaClaimService;

    @MockBean(name = "rbac")
    private RbacSecurity rbac;

    @MockBean(name = "claimAuthorization")
    private ClaimAuthorization claimAuthorization;

    private CeaClaimSubmitRequest validSubmitRequest() {
        return new CeaClaimSubmitRequest("CEA/2026/001", 10L, "2026-2027", CeaClaimType.CEA,
                "ABC School", "REG-1", "V", LocalDate.of(2026, 4, 1), LocalDate.of(2027, 3, 31),
                new BigDecimal("30000.00"), null, true);
    }

    private CeaClaimResponse responseWithStatus(CeaClaimStatus status) {
        Instant now = Instant.now();
        return new CeaClaimResponse(
                1L, "CEA/2026/001", 7L, "EMP-007", "Asha Rao", 10L, "Junior Rao", "2026-2027", CeaClaimType.CEA,
                "ABC School", "REG-1", "V", LocalDate.of(2026, 4, 1), LocalDate.of(2027, 3, 31),
                new BigDecimal("30000.00"), new BigDecimal("28125.00"), null, status,
                null, null, // verifiedByOfficerId, verifiedAt
                null, null, null, // sanctionOrderNo, sanctionDate, sanctionedByOfficerId
                null, null, // billNo, billDate
                null, null, // passedByOfficerId, passedAt
                false, null, false, null, // isPayrollProcessed, payrollBatchId, payrollInclusion, disbursedAt
                null, true, null, // supportingDocRef, spousalDeclarationAccepted, rejectionReason
                List.of(), now, now);
    }

    // ---- Employee self-service: submit (multipart) / my-claims ----

    @Test
    void submitClaim_resolvesEmployeeIdFromJwtClaim_returns201() throws Exception {
        when(rbac.hasPermission(any(), eq("CEA_CLAIM_SUBMIT"))).thenReturn(true);
        when(ceaClaimService.submitClaim(eq(7L), any(CeaClaimSubmitRequest.class), any(), any()))
                .thenReturn(responseWithStatus(CeaClaimStatus.SUBMITTED));

        MockMultipartFile requestPart = new MockMultipartFile("request", "", "application/json",
                objectMapper.writeValueAsBytes(validSubmitRequest()));
        MockMultipartFile filePart = new MockMultipartFile("files", "certificate.pdf", "application/pdf", "dummy".getBytes());

        mockMvc.perform(multipart("/api/v1/self-service/cea-claims")
                        .file(requestPart).file(filePart)
                        .param("documentTypes", "SCHOOL_CERTIFICATE")
                        .with(jwt().jwt(builder -> builder.claim("employee_id", "7"))
                                .authorities(new SimpleGrantedAuthority("ROLE_EMPLOYEE"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.claimStatus").value("SUBMITTED"));
    }

    @Test
    void submitClaim_withoutEmployeeIdClaim_returns400() throws Exception {
        when(rbac.hasPermission(any(), eq("CEA_CLAIM_SUBMIT"))).thenReturn(true);
        MockMultipartFile requestPart = new MockMultipartFile("request", "", "application/json",
                objectMapper.writeValueAsBytes(validSubmitRequest()));
        MockMultipartFile filePart = new MockMultipartFile("files", "certificate.pdf", "application/pdf", "dummy".getBytes());

        mockMvc.perform(multipart("/api/v1/self-service/cea-claims")
                        .file(requestPart).file(filePart)
                        .param("documentTypes", "SCHOOL_CERTIFICATE")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_EMPLOYEE"))))
                .andExpect(status().isBadRequest());
    }

    @Test
    @WithAnonymousUser
    void submitClaim_withoutAuthentication_returns401() throws Exception {
        MockMultipartFile requestPart = new MockMultipartFile("request", "", "application/json",
                objectMapper.writeValueAsBytes(validSubmitRequest()));
        MockMultipartFile filePart = new MockMultipartFile("files", "certificate.pdf", "application/pdf", "dummy".getBytes());

        mockMvc.perform(multipart("/api/v1/self-service/cea-claims")
                        .file(requestPart).file(filePart)
                        .param("documentTypes", "SCHOOL_CERTIFICATE"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void submitClaim_withoutSubmitPermission_returns403() throws Exception {
        when(rbac.hasPermission(any(), eq("CEA_CLAIM_SUBMIT"))).thenReturn(false);
        MockMultipartFile requestPart = new MockMultipartFile("request", "", "application/json",
                objectMapper.writeValueAsBytes(validSubmitRequest()));
        MockMultipartFile filePart = new MockMultipartFile("files", "certificate.pdf", "application/pdf", "dummy".getBytes());

        mockMvc.perform(multipart("/api/v1/self-service/cea-claims")
                        .file(requestPart).file(filePart)
                        .param("documentTypes", "SCHOOL_CERTIFICATE")
                        .with(jwt().jwt(builder -> builder.claim("employee_id", "7"))
                                .authorities(new SimpleGrantedAuthority("ROLE_EMPLOYEE"))))
                .andExpect(status().isForbidden());
    }

    @Test
    void myClaims_resolvesEmployeeIdFromJwtClaim_returns200() throws Exception {
        when(rbac.hasPermission(any(), eq("CEA_CLAIM_VIEW"))).thenReturn(true);
        when(ceaClaimService.listByEmployee(7L)).thenReturn(List.of(responseWithStatus(CeaClaimStatus.SUBMITTED)));

        mockMvc.perform(get("/api/v1/self-service/cea-claims/my-claims")
                        .with(jwt().jwt(builder -> builder.claim("employee_id", "7"))
                                .authorities(new SimpleGrantedAuthority("ROLE_EMPLOYEE"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].claimStatus").value("SUBMITTED"));
    }

    // ---- HR gate: pending-verification / verify ----

    @Test
    void pendingVerification_withHrViewPermission_returns200() throws Exception {
        when(rbac.hasPermission(any(), eq("CEA_HR_VIEW"))).thenReturn(true);
        when(ceaClaimService.pendingVerification(any())).thenReturn(List.of(responseWithStatus(CeaClaimStatus.SUBMITTED)));

        mockMvc.perform(get("/api/v1/admin/cea-claims/pending-verification")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_USER"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].claimStatus").value("SUBMITTED"));
    }

    @Test
    void pendingVerification_withoutHrViewPermission_returns403() throws Exception {
        when(rbac.hasPermission(any(), eq("CEA_HR_VIEW"))).thenReturn(false);

        mockMvc.perform(get("/api/v1/admin/cea-claims/pending-verification")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_USER"))))
                .andExpect(status().isForbidden());
    }

    @Test
    void verify_withHrVerifyPermission_returns200WithVerifiedStatus() throws Exception {
        when(claimAuthorization.ceaAction(any(), eq(1L), eq("CEA_HR_VERIFY"))).thenReturn(true);
        when(ceaClaimService.verifyClaim(eq(1L), eq(2L), any(CeaClaimVerifyRequest.class)))
                .thenReturn(responseWithStatus(CeaClaimStatus.VERIFIED));

        mockMvc.perform(put("/api/v1/admin/cea-claims/1/verify")
                        .with(jwt().jwt(builder -> builder.claim("employee_id", "2"))
                                .authorities(new SimpleGrantedAuthority("ROLE_USER")))
                        .contentType("application/json")
                        .content(objectMapper.writeValueAsString(new CeaClaimVerifyRequest(new BigDecimal("27000.00"), "Looks good"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.claimStatus").value("VERIFIED"));
    }

    @Test
    void verify_withoutHrVerifyPermission_returns403() throws Exception {
        when(claimAuthorization.ceaAction(any(), eq(1L), eq("CEA_HR_VERIFY"))).thenReturn(false);

        mockMvc.perform(put("/api/v1/admin/cea-claims/1/verify")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_USER")))
                        .contentType("application/json")
                        .content(objectMapper.writeValueAsString(new CeaClaimVerifyRequest(null, null))))
                .andExpect(status().isForbidden());
    }

    // ---- Finance gate: pending-bill-passing / pass-bill ----

    @Test
    void pendingBillPassing_withFinanceViewPermission_returns200() throws Exception {
        when(rbac.hasPermission(any(), eq("CEA_FINANCE_VIEW"))).thenReturn(true);
        when(ceaClaimService.pendingBillPassing(any())).thenReturn(List.of(responseWithStatus(CeaClaimStatus.VERIFIED)));

        mockMvc.perform(get("/api/v1/admin/cea-claims/pending-bill-passing")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_USER"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].claimStatus").value("VERIFIED"));
    }

    @Test
    void passBill_withFinanceSanctionPermission_returns200WithBillPassedStatus() throws Exception {
        when(claimAuthorization.ceaAction(any(), eq(1L), eq("CEA_FINANCE_SANCTION"))).thenReturn(true);
        CeaClaimBillPassRequest request = new CeaClaimBillPassRequest(
                new BigDecimal("27000.00"), "BILL/2027/001", LocalDate.of(2027, 4, 5), "SANCTION/2027/001", LocalDate.of(2027, 4, 5), "Sanctioned");
        when(ceaClaimService.passBill(eq(1L), eq(3L), any(CeaClaimBillPassRequest.class)))
                .thenReturn(responseWithStatus(CeaClaimStatus.BILL_PASSED));

        mockMvc.perform(put("/api/v1/admin/cea-claims/1/pass-bill")
                        .with(jwt().jwt(builder -> builder.claim("employee_id", "3"))
                                .authorities(new SimpleGrantedAuthority("ROLE_USER")))
                        .contentType("application/json")
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.claimStatus").value("BILL_PASSED"));
    }

    @Test
    void passBill_withoutFinanceSanctionPermission_returns403() throws Exception {
        when(claimAuthorization.ceaAction(any(), eq(1L), eq("CEA_FINANCE_SANCTION"))).thenReturn(false);
        CeaClaimBillPassRequest request = new CeaClaimBillPassRequest(
                new BigDecimal("27000.00"), "BILL/2027/001", LocalDate.of(2027, 4, 5), "SANCTION/2027/001", LocalDate.of(2027, 4, 5), null);

        mockMvc.perform(put("/api/v1/admin/cea-claims/1/pass-bill")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_USER")))
                        .contentType("application/json")
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isForbidden());
    }

    /** V265 fix: FINANCE_ADMIN was never a real seeded role - a plain USER-authority token with no CEA_FINANCE_SANCTION grant must stay forbidden (this is the exact gap V265 closes). */
    @Test
    void passBill_withOnlyLegacyFinanceAdminAuthority_stillReturns403() throws Exception {
        when(claimAuthorization.ceaAction(any(), eq(1L), eq("CEA_FINANCE_SANCTION"))).thenReturn(false);
        CeaClaimBillPassRequest request = new CeaClaimBillPassRequest(
                new BigDecimal("27000.00"), "BILL/2027/001", LocalDate.of(2027, 4, 5), "SANCTION/2027/001", LocalDate.of(2027, 4, 5), null);

        mockMvc.perform(put("/api/v1/admin/cea-claims/1/pass-bill")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_FINANCE_ADMIN")))
                        .contentType("application/json")
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isForbidden());
    }

    // ---- Shared read surfaces ----

    @Test
    void listAll_withAnyAdminViewPermission_returns200() throws Exception {
        when(rbac.hasPermission(any(), eq("CEA_HR_VIEW"))).thenReturn(true);
        when(ceaClaimService.listAll(any())).thenReturn(List.of(responseWithStatus(CeaClaimStatus.DISBURSED)));

        mockMvc.perform(get("/api/v1/admin/cea-claims").with(jwt().authorities(new SimpleGrantedAuthority("ROLE_USER"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].claimStatus").value("DISBURSED"));
    }

    @Test
    void listAll_withNoAdminViewPermission_returns403() throws Exception {
        when(rbac.hasPermission(any(), eq("CEA_HR_VIEW"))).thenReturn(false);
        when(rbac.hasPermission(any(), eq("CEA_FINANCE_VIEW"))).thenReturn(false);
        when(rbac.hasPermission(any(), eq("CEA_REGISTER_VIEW"))).thenReturn(false);

        mockMvc.perform(get("/api/v1/admin/cea-claims").with(jwt().authorities(new SimpleGrantedAuthority("ROLE_USER"))))
                .andExpect(status().isForbidden());
    }

    @Test
    void register_withRegisterViewPermission_returns200() throws Exception {
        when(rbac.hasPermission(any(), eq("CEA_REGISTER_VIEW"))).thenReturn(true);
        when(ceaClaimService.register(any(), any(), any(), any(), any()))
                .thenReturn(new in.gov.jci.hrms.dto.CeaClaimRegisterResponse(
                        List.of(responseWithStatus(CeaClaimStatus.BILL_PASSED)), 1, BigDecimal.TEN, BigDecimal.TEN, BigDecimal.TEN));

        mockMvc.perform(get("/api/v1/admin/cea-claims/register").with(jwt().authorities(new SimpleGrantedAuthority("ROLE_USER"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalCount").value(1));
    }

    @Test
    void register_withoutRegisterViewPermission_returns403() throws Exception {
        when(rbac.hasPermission(any(), eq("CEA_REGISTER_VIEW"))).thenReturn(false);

        mockMvc.perform(get("/api/v1/admin/cea-claims/register").with(jwt().authorities(new SimpleGrantedAuthority("ROLE_USER"))))
                .andExpect(status().isForbidden());
    }

    // ---- Reject (either gate) ----

    @Test
    void reject_withHrVerifyPermission_returns200WithRejectedStatus() throws Exception {
        when(claimAuthorization.ceaReject(any(), eq(1L))).thenReturn(true);
        when(ceaClaimService.rejectClaim(eq(1L), eq(2L), eq("Ineligible school")))
                .thenReturn(responseWithStatus(CeaClaimStatus.REJECTED));

        mockMvc.perform(put("/api/v1/admin/cea-claims/1/reject")
                        .with(jwt().jwt(builder -> builder.claim("employee_id", "2"))
                                .authorities(new SimpleGrantedAuthority("ROLE_USER")))
                        .contentType("application/json")
                        .content(objectMapper.writeValueAsString(new CeaClaimRejectRequest("Ineligible school"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.claimStatus").value("REJECTED"));
    }

    @Test
    void reject_withFinanceSanctionPermission_returns200WithRejectedStatus() throws Exception {
        when(claimAuthorization.ceaReject(any(), eq(1L))).thenReturn(true);
        when(ceaClaimService.rejectClaim(eq(1L), eq(3L), eq("Amount overclaimed")))
                .thenReturn(responseWithStatus(CeaClaimStatus.REJECTED));

        mockMvc.perform(put("/api/v1/admin/cea-claims/1/reject")
                        .with(jwt().jwt(builder -> builder.claim("employee_id", "3"))
                                .authorities(new SimpleGrantedAuthority("ROLE_USER")))
                        .contentType("application/json")
                        .content(objectMapper.writeValueAsString(new CeaClaimRejectRequest("Amount overclaimed"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.claimStatus").value("REJECTED"));
    }

    @Test
    void verify_serviceThrowsBusinessRuleViolation_returns400() throws Exception {
        when(claimAuthorization.ceaAction(any(), eq(1L), eq("CEA_HR_VERIFY"))).thenReturn(true);
        when(ceaClaimService.verifyClaim(eq(1L), eq(2L), any(CeaClaimVerifyRequest.class)))
                .thenThrow(new BusinessRuleViolationException("CEA claim 1 must be SUBMITTED to verify but is VERIFIED"));

        mockMvc.perform(put("/api/v1/admin/cea-claims/1/verify")
                        .with(jwt().jwt(builder -> builder.claim("employee_id", "2"))
                                .authorities(new SimpleGrantedAuthority("ROLE_USER")))
                        .contentType("application/json")
                        .content(objectMapper.writeValueAsString(new CeaClaimVerifyRequest(null, null))))
                .andExpect(status().isBadRequest());
    }
}
