package in.gov.jci.hrms.controller;
import in.gov.jci.hrms.repository.GradeScaleMasterRepository;
import in.gov.jci.hrms.security.RbacSecurity;
import in.gov.jci.hrms.service.PostManagementMasterLookupService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import java.util.List;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(SanctionedStrengthLookupController.class)
@Import(WebMvcSecuritySliceConfig.class)
@WithMockUser
class SanctionedStrengthLookupControllerTest {
    @Autowired MockMvc mvc;
    @MockBean PostManagementMasterLookupService service;
    @MockBean GradeScaleMasterRepository grades;
    @MockBean(name="rbac") RbacSecurity rbac;
    @Test void deniedWithoutEstablishmentSubmissionPermission() throws Exception {
        mvc.perform(get("/api/v1/post-management/sanctioned-strength/lookups")).andExpect(status().isForbidden());
        verifyNoInteractions(service, grades);
    }
    @Test void establishmentMakerCanReadChoices() throws Exception {
        when(rbac.hasPostManagementPermission(any(), eq("POST_ESTABLISHMENT_SUBMIT"))).thenReturn(true);
        when(grades.findAllByOrderByHierarchyLevelAsc()).thenReturn(List.of());
        mvc.perform(get("/api/v1/post-management/sanctioned-strength/lookups")).andExpect(status().isOk())
            .andExpect(jsonPath("$.gradeScales").isArray());
    }
}
