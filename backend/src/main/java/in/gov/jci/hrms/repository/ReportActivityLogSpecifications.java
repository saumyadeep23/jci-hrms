package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.ReportActivityLog;
import org.springframework.data.jpa.domain.Specification;

import java.time.Instant;

/** Builds the History & Audit tab's report-activity filter query - see ReportActivityLogRepository's own javadoc for why this is a Specification rather than a static JPQL string. */
public final class ReportActivityLogSpecifications {

    private ReportActivityLogSpecifications() {
    }

    public static Specification<ReportActivityLog> matching(String reportType, Long batchId, Long actorEmployeeId,
                                                              Instant fromDate, Instant toDate) {
        return (root, query, cb) -> {
            var predicates = cb.conjunction();
            if (reportType != null) {
                predicates = cb.and(predicates, cb.equal(root.get("reportType"), reportType));
            }
            if (batchId != null) {
                predicates = cb.and(predicates, cb.equal(root.get("batch").get("id"), batchId));
            }
            if (actorEmployeeId != null) {
                predicates = cb.and(predicates, cb.equal(root.get("actorEmployee").get("id"), actorEmployeeId));
            }
            if (fromDate != null) {
                predicates = cb.and(predicates, cb.greaterThanOrEqualTo(root.get("generatedAt"), fromDate));
            }
            if (toDate != null) {
                predicates = cb.and(predicates, cb.lessThanOrEqualTo(root.get("generatedAt"), toDate));
            }
            return predicates;
        };
    }
}
