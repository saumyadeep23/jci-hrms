package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.fixture.RpTestFixtureFactory;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Controller guards must consult application DB assignments, never JWT role claims. */
@SpringBootTest @AutoConfigureMockMvc
class RpCaseControllerSecurityTest {
 @Autowired MockMvc mvc; @Autowired RpTestFixtureFactory fixture; private RpTestFixtureFactory.Fixture f;
 @BeforeEach void setUp(){f=fixture.create(1);}
 @Test void recorderCannotApprovePanel() throws Exception { mvc.perform(post("/api/v1/post-management/rp-cases/{id}/approve-panel",UUID.randomUUID()).with(as(f.recorder(),"HR_ADMIN")).contentType(MediaType.APPLICATION_JSON).content("{\"entries\":[{\"employeeId\":1,\"meritRank\":1,\"reserve\":false}]}" )).andExpect(status().isForbidden()); }
 @Test void approverCannotRecordScores() throws Exception { mvc.perform(post("/api/v1/post-management/rp-cases/{id}/scores",UUID.randomUUID()).with(as(f.approver(),"HR_ADMIN_PERS")).contentType(MediaType.APPLICATION_JSON).content("{\"candidateId\":1,\"written\":60,\"apar\":60,\"service\":60}" )).andExpect(status().isForbidden()); }
 @Test void claimsAloneCannotBypassDatabaseGrant() throws Exception { var stranger=f.candidates().get(4); mvc.perform(post("/api/v1/post-management/rp-cases/{id}/approve-panel",UUID.randomUUID()).with(as(stranger,"HR_ADMIN")).contentType(MediaType.APPLICATION_JSON).content("{\"entries\":[{\"employeeId\":1,\"meritRank\":1,\"reserve\":false}]}" )).andExpect(status().isForbidden()); }
 private org.springframework.test.web.servlet.request.RequestPostProcessor as(in.gov.jci.hrms.entity.Employee e,String role){return jwt().jwt(j->j.subject("rp-"+e.getId()).claim("employee_id",e.getId())).authorities(new SimpleGrantedAuthority("ROLE_"+role));}
}
