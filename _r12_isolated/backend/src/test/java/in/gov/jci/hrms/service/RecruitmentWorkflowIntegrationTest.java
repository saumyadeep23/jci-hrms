package in.gov.jci.hrms.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Focused Release-10 fail-closed contract; persistence lifecycle is covered by the disposable schema suite. */
class RecruitmentWorkflowIntegrationTest {
 @Test void missingSeatFailsClosedWithoutBusinessWrite() {
  JdbcTemplate jdbc=mock(JdbcTemplate.class); when(jdbc.queryForList(anyString(), any(), any(), any())).thenReturn(List.of());
  RecruitmentService service=new RecruitmentService(jdbc,mock(PostMovementService.class),new ObjectMapper());
  assertThatThrownBy(()->service.create(Map.of("mode","EXISTING_SEAT","businessDate","2026-10-03","postId",99),"maker"))
    .isInstanceOf(BusinessRuleViolationException.class).hasMessage("MISSING_SEAT");
  verify(jdbc,never()).update(startsWith("insert into recruitment_requisitions"), any(Object[].class));
 }
 @Test void newSeatRequiresControlledPostManagementRequestBeforeAnyRequisitionWrite() {
  JdbcTemplate jdbc=mock(JdbcTemplate.class);
  RecruitmentService service=new RecruitmentService(jdbc,mock(PostMovementService.class),new ObjectMapper());
  assertThatThrownBy(()->service.create(Map.of("mode","NEW_SEAT","businessDate","2026-10-03","sanctionedGroupId",9),"maker"))
    .isInstanceOf(BusinessRuleViolationException.class).hasMessage("POST_MANAGEMENT_REQUEST_REQUIRED");
  verify(jdbc,never()).update(startsWith("insert into recruitment_requisitions"), any(Object[].class));
 }
}
