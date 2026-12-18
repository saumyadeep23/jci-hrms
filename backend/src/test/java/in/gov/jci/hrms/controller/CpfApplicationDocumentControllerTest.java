package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.entity.CpfApplication;
import in.gov.jci.hrms.repository.CpfApplicationRepository;
import in.gov.jci.hrms.service.DocumentStorageService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import java.util.Optional;
import java.util.UUID;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(CpfApplicationDocumentController.class)
@Import(WebMvcSecuritySliceConfig.class)
class CpfApplicationDocumentControllerTest {
    @Autowired MockMvc mvc;
    @MockBean CpfApplicationRepository applications;
    @MockBean DocumentStorageService storage;
    private final UUID id = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private String path(int index) { return "/api/v1/payroll/trust/withdrawal-applications/" + id + "/documents/" + index; }

    @ParameterizedTest
    @ValueSource(strings = {"FIN_ADMIN_CPF", "FIN_MAKER_CPF", "FIN_ADMIN"})
    void downloadsOnlyTheDocumentLinkedToTheApplication(String role) throws Exception {
        CpfApplication application = mock(CpfApplication.class);
        when(application.getSubmittedDocuments()).thenReturn("[{\"documentName\":\"Declaration\",\"s3Key\":\"documents/cpf/proof.pdf\",\"originalFilename\":\"proof.pdf\"}]");
        when(applications.findById(id)).thenReturn(Optional.of(application));
        when(storage.read("documents/cpf/proof.pdf")).thenReturn(new byte[] {1, 2, 3});
        mvc.perform(get(path(0)).with(user("finance").roles(role)))
                .andExpect(status().isOk()).andExpect(content().bytes(new byte[] {1, 2, 3}))
                .andExpect(header().string("Cache-Control", "no-store"));
        verify(storage).read("documents/cpf/proof.pdf");
    }

    @ParameterizedTest
    @ValueSource(strings = {"USER", "CPF_ADMIN", "FINANCE_ADMIN"})
    void unrelatedRolesCannotReadDocuments(String role) throws Exception {
        mvc.perform(get(path(0)).with(user("other").roles(role))).andExpect(status().isForbidden());
        verifyNoInteractions(storage);
    }

    @Test
    void invalidDocumentIndexCannotReadStorage() throws Exception {
        CpfApplication application = mock(CpfApplication.class);
        when(application.getSubmittedDocuments()).thenReturn("[]");
        when(applications.findById(id)).thenReturn(Optional.of(application));
        mvc.perform(get(path(9)).with(user("finance").roles("FIN_ADMIN_CPF"))).andExpect(status().isNotFound());
        verifyNoInteractions(storage);
    }
}
