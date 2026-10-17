package in.gov.jci.hrms.controller;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import in.gov.jci.hrms.exception.ConcurrencyConflictException;
import in.gov.jci.hrms.security.RbacPermission;
import in.gov.jci.hrms.security.RbacSecurity;
import in.gov.jci.hrms.service.PersonalFileService;
import in.gov.jci.hrms.service.PersonalFileVerificationService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(PersonalFileController.class)
@Import(WebMvcSecuritySliceConfig.class)
class PersonalFileVerificationControllerTest {
    @Autowired MockMvc mockMvc;
    @MockBean PersonalFileService files;
    @MockBean(name = "rbac") RbacSecurity rbac;
    @MockBean PersonalFileVerificationService verification;

    @Test @WithAnonymousUser
    void verifyWithoutAuthenticationReturns401() throws Exception {
        mockMvc.perform(post("/api/v1/employees/2801/personal-file/71/verify")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"expectedVersion\":4}"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(verification);
    }

    @Test @WithAnonymousUser
    void rejectWithoutAuthenticationReturns401() throws Exception {
        mockMvc.perform(post("/api/v1/employees/2801/personal-file/71/reject")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"expectedVersion\":4,\"reason\":\"invalid\"}"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(verification);
    }

    @Test
    void authenticatedCallerWithoutVerifyPermissionReturns403() throws Exception {
        when(rbac.hasPermissionInScope(any(), eq(RbacPermission.PERSONAL_FILE_VERIFY), eq(2801L))).thenReturn(false);
        mockMvc.perform(post("/api/v1/employees/2801/personal-file/71/verify").with(jwt())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"expectedVersion\":4}"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(verification);
    }

    @Test
    void staleVersionUsesEstablished409Contract() throws Exception {
        when(rbac.hasPermissionInScope(any(), eq(RbacPermission.PERSONAL_FILE_VERIFY), eq(2801L))).thenReturn(true);
        doThrow(new ConcurrencyConflictException("PERSONAL_FILE_STALE_DECISION"))
                .when(verification).verifyDocument(eq(71L), eq(3L), isNull(), any());
        mockMvc.perform(post("/api/v1/employees/2801/personal-file/71/verify").with(jwt())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"expectedVersion\":3}"))
                .andExpect(status().isConflict());
    }
}
