package in.gov.jci.hrms.testsupport;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** V3's designation-title invariant (restored by V117): an active title is unique, distinct legitimate titles are not blocked. Everything rolls back. */
@SpringBootTest
class DesignationTitleInvariantIT {
    @Autowired JdbcTemplate jdbc; @Autowired PlatformTransactionManager txm;

    @Test void anActiveDuplicateTitleIsRejected_distinctAndSoftDeletedTitlesAreAllowed() {
        assertThat(jdbc.queryForObject("select count(*) from pg_indexes where indexname = 'uq_designations_title_active'", Integer.class)).isEqualTo(1);
        new TransactionTemplate(txm).executeWithoutResult(s -> {
            s.setRollbackOnly();
            jdbc.update("insert into designations(title) values ('INVARIANT TEST MANAGER (O/M)')");
            jdbc.update("insert into designations(title) values ('INVARIANT TEST MANAGER (IT)')");                       // distinct, similar - legitimate
            jdbc.update("insert into designations(title, deleted_at) values ('INVARIANT TEST MANAGER (O/M)', now())");   // soft-deleted twin - allowed
            assertThatThrownBy(() -> jdbc.update("insert into designations(title) values ('INVARIANT TEST MANAGER (O/M)')")).isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("uq_designations_title_active");
        });
        assertThat(jdbc.queryForObject("select count(*) from designations where title like 'INVARIANT TEST%'", Integer.class)).isZero();
    }
}
