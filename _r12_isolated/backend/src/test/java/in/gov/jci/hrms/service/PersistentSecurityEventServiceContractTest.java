package in.gov.jci.hrms.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.lang.reflect.Method;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.*;

/** Dedicated contract checks for persistent V137 event recording; no database is contacted. */
class PersistentSecurityEventServiceContractTest {
    @Test void springCreatesTheServiceUsingItsProductionDependencies() {
        JdbcTemplate jdbc=mock(JdbcTemplate.class);
        new ApplicationContextRunner()
            .withBean(JdbcTemplate.class,()->jdbc)
            .withBean(ObjectMapper.class,ObjectMapper::new)
            .withBean(PersistentSecurityEventService.class)
            .run(context->assertThat(context).hasSingleBean(PersistentSecurityEventService.class));
    }

    @Test void recordIsRequiresNewAndWritesAChainHeadEventAndAdvancedHead() throws Exception {
        JdbcTemplate jdbc=mock(JdbcTemplate.class);
        when(jdbc.queryForMap(contains("for update"), any(Object[].class))).thenReturn(Map.of("next_sequence",1L,"last_hash","0".repeat(64)));
        PersistentSecurityEventService service=new PersistentSecurityEventService(jdbc,new ObjectMapper(),Clock.fixed(Instant.parse("2030-01-02T03:04:05Z"),ZoneOffset.UTC));
        UUID correlation=UUID.fromString("00000000-0000-0000-0000-000000000777");
        service.record("SECURITY_ADMISSION","HIGH",901L,902L,correlation,"SAFE_REJECTION",Map.of("outcome","REJECTED"));
        verify(jdbc,times(3)).update(anyString(),any(Object[].class));
        Method method=PersistentSecurityEventService.class.getMethod("record",String.class,String.class,Long.class,Long.class,UUID.class,String.class,Map.class);
        assertThat(method.getAnnotation(Transactional.class).propagation()).isEqualTo(Propagation.REQUIRES_NEW);
    }
}
