package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.entity.MinorityClassification;
import in.gov.jci.hrms.entity.ReligionMaster;
import in.gov.jci.hrms.repository.ReligionMasterRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** ML02/PIM19-21-equivalent for Religion: the dropdown is backend-driven (mirrors MasterStateControllerTest), not hard-coded in the frontend. */
@WebMvcTest(ReligionMasterController.class)
@Import(WebMvcSecuritySliceConfig.class)
class ReligionMasterControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private ReligionMasterRepository religionMasterRepository;

    @Test
    @WithMockUser(roles = "EMPLOYEE")
    void list_asAnyAuthenticatedEmployee_returns200() throws Exception {
        when(religionMasterRepository.findByActiveTrueOrderByLabelAsc())
                .thenReturn(List.of(new ReligionMaster("MUSLIM", "Muslim", MinorityClassification.MINORITY, true)));

        mockMvc.perform(get("/api/v1/master/religions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].code").value("MUSLIM"))
                .andExpect(jsonPath("$[0].label").value("Muslim"))
                .andExpect(jsonPath("$[0].minorityClassification").value("MINORITY"));
    }

    @Test
    @WithAnonymousUser
    void list_withoutAuthentication_returns401() throws Exception {
        mockMvc.perform(get("/api/v1/master/religions"))
                .andExpect(status().isUnauthorized());
    }
}
