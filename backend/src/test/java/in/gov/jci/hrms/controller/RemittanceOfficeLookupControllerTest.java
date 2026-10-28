package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.entity.RegionalOffice;
import in.gov.jci.hrms.repository.RegionalOfficeRepository;
import in.gov.jci.hrms.security.RbacSecurity;
import in.gov.jci.hrms.security.ScopedAccess;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Set;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(RemittanceOfficeLookupController.class)
@Import(WebMvcSecuritySliceConfig.class)
@WithMockUser
class RemittanceOfficeLookupControllerTest {
    @Autowired MockMvc mvc;
    @MockBean(name = "rbac") RbacSecurity rbac;
    @MockBean RegionalOfficeRepository offices;

    private RegionalOffice office(long id, boolean active) {
        RegionalOffice office = mock(RegionalOffice.class);
        when(office.getId()).thenReturn(id);
        when(office.getName()).thenReturn("Office " + id);
        when(office.isActive()).thenReturn(active);
        return office;
    }

    @Test void unrelatedHrPermissionDoesNotGrantFinanceLookup() throws Exception {
        when(rbac.hasPostManagementPermission(any(), anyString())).thenReturn(true);
        mvc.perform(get("/api/v1/remittance/lookups/offices")).andExpect(status().isForbidden());
        verifyNoInteractions(offices);
    }

    @Test void financeMakerNeedsNoPostManagementPermissionAndSeesOnlyScope() throws Exception {
        when(rbac.hasPermission(any(), eq("REMITTANCE_PREPARE"))).thenReturn(true);
        when(rbac.resolveScopedAccess(any(), eq("REMITTANCE_PREPARE")))
                .thenReturn(ScopedAccess.offices(Set.of(1L, 3L)));
        List<RegionalOffice> available = List.of(office(1, true), office(2, true), office(3, false));
        when(offices.findAll()).thenReturn(available);
        mvc.perform(get("/api/v1/remittance/lookups/offices"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.allJci").value(false))
                .andExpect(jsonPath("$.offices.length()").value(1))
                .andExpect(jsonPath("$.offices[0].id").value(1));
        verify(rbac, never()).hasPostManagementPermission(any(), anyString());
    }

    @Test void allJciCanChooseAllActiveOffices() throws Exception {
        when(rbac.hasPermission(any(), eq("REMITTANCE_PREPARE"))).thenReturn(true);
        when(rbac.resolveScopedAccess(any(), anyString())).thenReturn(ScopedAccess.allJci());
        List<RegionalOffice> available = List.of(office(1, true), office(2, true));
        when(offices.findAll()).thenReturn(available);
        mvc.perform(get("/api/v1/remittance/lookups/offices"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.allJci").value(true))
                .andExpect(jsonPath("$.offices.length()").value(2));
    }

    @Test void selfOrUnresolvableScopeReturnsNoOffices() throws Exception {
        when(rbac.hasPermission(any(), eq("REMITTANCE_PREPARE"))).thenReturn(true);
        when(rbac.resolveScopedAccess(any(), anyString())).thenReturn(ScopedAccess.none());
        mvc.perform(get("/api/v1/remittance/lookups/offices"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.allJci").value(false))
                .andExpect(jsonPath("$.offices").isEmpty());
        verifyNoInteractions(offices);
    }
}
