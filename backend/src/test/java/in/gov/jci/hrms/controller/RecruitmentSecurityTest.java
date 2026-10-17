package in.gov.jci.hrms.controller;

import org.junit.jupiter.api.Test;
import org.springframework.security.access.prepost.PreAuthorize;
import java.lang.reflect.Method;
import static org.assertj.core.api.Assertions.assertThat;

/** Ensures every Release-10 mutation/read endpoint remains database-RBAC gated. */
class RecruitmentSecurityTest {
 @Test void everyRecruitmentEndpointUsesDatabaseBackedPostManagementPermission() {
  for (Method method : RecruitmentController.class.getDeclaredMethods()) {
   if (method.isSynthetic()) continue;
   PreAuthorize gate=method.getAnnotation(PreAuthorize.class);
   assertThat(gate).as(method.getName()).isNotNull();
   assertThat(gate.value()).contains("@rbac.hasPostManagementPermission(authentication");
  }
 }
}
