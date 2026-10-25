package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.ReportActivityLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

/**
 * History & Audit tab's report-activity filter (V244). Filtering is done via JpaSpecificationExecutor
 * (see ReportActivityLogSpecifications) rather than a single static JPQL string with "(:param IS NULL
 * OR col = :param)" branches for every optional filter - that pattern hit a real bug against
 * Postgres: a bare "? IS NULL" with no typed column on that side of the OR gives the JDBC driver
 * nothing to infer the bind parameter's SQL type from, and a nullable java.time.Instant parameter
 * (unlike String/Long, which the driver happened to infer anyway) failed outright with "could not
 * determine data type of parameter". A Specification only adds a predicate when its filter value is
 * actually non-null, so a null filter never generates a parameter at all.
 */
public interface ReportActivityLogRepository extends JpaRepository<ReportActivityLog, Long>, JpaSpecificationExecutor<ReportActivityLog> {
}
