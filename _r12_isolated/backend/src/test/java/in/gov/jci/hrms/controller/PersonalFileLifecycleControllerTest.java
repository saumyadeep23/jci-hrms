package in.gov.jci.hrms.controller;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import in.gov.jci.hrms.exception.ConcurrencyConflictException;
import in.gov.jci.hrms.security.EmployeeSecurity;
import in.gov.jci.hrms.security.RbacPermission;
import in.gov.jci.hrms.security.RbacSecurity;
import in.gov.jci.hrms.service.PersonalFileService;
import in.gov.jci.hrms.service.PersonalFileVerificationService;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** P2 endpoint gating with the REAL SecurityConfig: authentication, first-gate authorisation, BOLA on the URL, and the absence of any generic lifecycle-mutation endpoint. */
@WebMvcTest(PersonalFileController.class)
@Import({WebMvcSecuritySliceConfig.class, EmployeeSecurity.class})
class PersonalFileLifecycleControllerTest {
    @Autowired MockMvc mockMvc;
    @MockBean PersonalFileService files;
    @MockBean(name = "rbac") RbacSecurity rbac;
    @MockBean PersonalFileVerificationService verification;

    private static final String BASE = "/api/v1/employees/2801/personal-file";
    private static RequestPostProcessor caller(long employeeId) { return jwt().jwt(j -> j.subject("u" + employeeId).claim("employee_id", employeeId)); }
    private MockMultipartFile pdf() { return new MockMultipartFile("file", "new.pdf", "application/pdf", "%PDF-1.4".getBytes()); }
    private String acknowledgementId() { return UUID.randomUUID().toString(); }

    @Test @WithAnonymousUser void anonymousCannotReplaceListHistoryPreviewOrDownload() throws Exception {
        mockMvc.perform(multipart(BASE + "/71/replacements").file(pdf()).param("expectedVersion", "4")).andExpect(status().isUnauthorized());
        mockMvc.perform(get(BASE + "/71/versions")).andExpect(status().isUnauthorized());
        mockMvc.perform(get(BASE + "/71/preview")).andExpect(status().isUnauthorized());
        mockMvc.perform(get(BASE + "/71/download")).andExpect(status().isUnauthorized());
        verifyNoInteractions(files, verification);
    }

    @Test void replacementWithoutUploadAuthorityOverAnotherEmployee_is403_andNeverReachesTheService() throws Exception {
        when(rbac.hasPermissionInScope(any(), eq(RbacPermission.PERSONAL_FILE_UPLOAD), eq(2801L))).thenReturn(false);
        mockMvc.perform(multipart(BASE + "/71/replacements").file(pdf()).param("expectedVersion", "4").param("privacyAcknowledgementId", acknowledgementId()).with(caller(9999))).andExpect(status().isForbidden());
        verifyNoInteractions(files);
    }

    @Test void historyAndHistoricalContent_forAnotherEmployeeWithoutScope_are403() throws Exception {
        when(rbac.hasPermissionInScope(any(), eq(RbacPermission.PERSONAL_FILE_VIEW), eq(2801L))).thenReturn(false);
        for (String path : List.of("/71/versions", "/71/preview", "/71/download")) mockMvc.perform(get(BASE + path).with(caller(9999))).andExpect(status().isForbidden());
        verifyNoInteractions(files);
    }

    @Test void inScopeHrCanReachHistoryAndReplacement_andTheServiceStillReauthorises() throws Exception {
        when(rbac.hasPermissionInScope(any(), eq(RbacPermission.PERSONAL_FILE_VIEW), eq(2801L))).thenReturn(true);
        when(rbac.hasPermissionInScope(any(), eq(RbacPermission.PERSONAL_FILE_UPLOAD), eq(2801L))).thenReturn(true);
        when(files.history(eq(2801L), eq(71L), any())).thenReturn(List.of());
        mockMvc.perform(get(BASE + "/71/versions").with(caller(2802))).andExpect(status().isOk());
        verify(files).history(eq(2801L), eq(71L), any());
        mockMvc.perform(multipart(BASE + "/71/replacements").file(pdf()).param("expectedVersion", "4").param("privacyAcknowledgementId", acknowledgementId()).with(caller(2802))).andExpect(status().isCreated());
        verify(files).replace(any(), eq(2801L), eq(71L), eq(4L), isNull(), any(), isNull(), isNull(), isNull(), any(UUID.class));
    }

    @Test void employeeMayReachOwnHistoryAndReplacementEndpoints_serviceDecidesPolicy() throws Exception {
        when(files.history(eq(2801L), eq(71L), any())).thenReturn(List.of());
        mockMvc.perform(get(BASE + "/71/versions").with(caller(2801))).andExpect(status().isOk());
        mockMvc.perform(multipart(BASE + "/71/replacements").file(pdf()).param("expectedVersion", "4").param("privacyAcknowledgementId", acknowledgementId()).with(caller(2801))).andExpect(status().isCreated());
    }

    @Test void clientCannotSupplyChainVersionOrLifecycleFlags_theyAreNotBoundToAnything() throws Exception {
        when(rbac.hasPermissionInScope(any(), eq(RbacPermission.PERSONAL_FILE_UPLOAD), eq(2801L))).thenReturn(true);
        mockMvc.perform(multipart(BASE + "/71/replacements").file(pdf()).param("expectedVersion", "4").param("privacyAcknowledgementId", acknowledgementId())
                .param("logicalDocumentId", "00000000-0000-0000-0000-000000000000").param("versionNumber", "99").param("currentVersion", "true").param("verificationStatus", "VERIFIED").param("supersededAt", "2000-01-01T00:00:00Z")
                .with(caller(2802))).andExpect(status().isCreated());
        verify(files).replace(any(), eq(2801L), eq(71L), eq(4L), isNull(), any(), isNull(), isNull(), isNull(), any(UUID.class));   // the service method has no parameter for any client lifecycle fields
    }

    @Test void replacementMissingExpectedVersion_isABadRequest() throws Exception {
        when(rbac.hasPermissionInScope(any(), eq(RbacPermission.PERSONAL_FILE_UPLOAD), eq(2801L))).thenReturn(true);
        mockMvc.perform(multipart(BASE + "/71/replacements").file(pdf()).param("privacyAcknowledgementId", acknowledgementId()).with(caller(2802))).andExpect(status().isBadRequest());
        verifyNoInteractions(files);
    }

    @Test void pendingReplacementAndStaleConflicts_use409() throws Exception {
        when(rbac.hasPermissionInScope(any(), eq(RbacPermission.PERSONAL_FILE_UPLOAD), eq(2801L))).thenReturn(true);
        when(files.replace(any(), eq(2801L), eq(71L), eq(4L), any(), any(), any(), any(), any(), any(UUID.class))).thenThrow(new ConcurrencyConflictException("PERSONAL_FILE_PENDING_REPLACEMENT_EXISTS"));
        mockMvc.perform(multipart(BASE + "/71/replacements").file(pdf()).param("expectedVersion", "4").param("privacyAcknowledgementId", acknowledgementId()).with(caller(2802))).andExpect(status().isConflict());
    }

    @Test void thereIsNoGenericLifecycleMutationEndpoint() throws Exception {
        when(rbac.hasPermissionInScope(any(), any(), any())).thenReturn(true);
        RequestPostProcessor hr = caller(2802);
        for (String path : List.of("/71", "/71/current", "/71/status", "/71/supersede", "/71/set-current", "/71/versions/1/current")) {
            for (var builder : List.of(put(BASE + path), patch(BASE + path), delete(BASE + path), post(BASE + path))) {
                mockMvc.perform(builder.with(hr).contentType("application/json").content("{\"currentVersion\":true,\"verificationStatus\":\"VERIFIED\"}"))
                        .andExpect(result -> { int s = result.getResponse().getStatus(); if (s != 404 && s != 405 && s != 403) throw new AssertionError("Unexpected mutation route " + path + " => " + s); });
            }
        }
        verifyNoInteractions(verification);
        verify(files, never()).replace(any(), any(), any(), any(), any(), any(), any(), any(), any());
    }
}
