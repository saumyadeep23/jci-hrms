package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.fixture.RpTestFixtureFactory;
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

/** Release 09 permissions come from persisted ALL_JCI assignments, never token claims. */
@SpringBootTest @AutoConfigureMockMvc
class RpPromotionOrderSecurityTest {
 @Autowired MockMvc mvc; @Autowired RpTestFixtureFactory fixture; private RpTestFixtureFactory.Fixture f;
 @BeforeEach void setup(){ f=fixture.create(1); }
 @Test void makerCannotExecuteOrReserveDraw() throws Exception {
  mvc.perform(post("/api/v1/post-management/promotion-orders/{id}/execute","00000000-0000-0000-0000-000000000001").with(as(f.maker(),"HR_ADMIN_PERS"))).andExpect(status().isForbidden());
  mvc.perform(post("/api/v1/post-management/promotion-orders/reserve-draw").with(as(f.maker(),"HR_ADMIN_PERS")).contentType(MediaType.APPLICATION_JSON).content("{\"reservePanelEntryId\":1,\"targetPostId\":1,\"effectiveDate\":\"2026-10-03\",\"orderNumber\":\"RP-SEC\",\"idempotencyKey\":\"rp-sec-key\",\"triggerCode\":\"PRIMARY_DECLINED\",\"competentAuthorityReference\":\"CA-1\"}")).andExpect(status().isForbidden());
 }
 @Test void approverCannotExecuteDespiteJwtClaim() throws Exception {
  mvc.perform(post("/api/v1/post-management/promotion-orders/{id}/execute","00000000-0000-0000-0000-000000000002").with(as(f.approver(),"HR_ADMIN_PERS"))).andExpect(status().isForbidden());
 }
 @Test void viewerCannotRetry() throws Exception {
  mvc.perform(post("/api/v1/post-management/promotion-orders/{id}/retry","00000000-0000-0000-0000-000000000003").with(as(f.viewer(),"HR_ADMIN_PERS"))).andExpect(status().isForbidden());
 }
 private org.springframework.test.web.servlet.request.RequestPostProcessor as(Employee employee,String claimedRole){return jwt().jwt(j->j.subject("rp-"+employee.getId()).claim("employee_id",employee.getId())).authorities(new SimpleGrantedAuthority("ROLE_"+claimedRole));}
}
