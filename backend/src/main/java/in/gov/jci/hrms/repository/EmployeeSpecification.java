package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeEmploymentCategory;
import in.gov.jci.hrms.entity.EmployeeFunctionalRoleAssignment;
import in.gov.jci.hrms.entity.EmploymentCategory;
import in.gov.jci.hrms.security.ScopedAccess;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Subquery;
import org.springframework.data.jpa.domain.Specification;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Employee Directory filtering (search/roId/designationId/departmentId/employmentType/status) -
 * deletedAt IS NULL is deliberately not repeated here since Employee's own
 * {@code @SQLRestriction("deleted_at IS NULL")} already applies to every query Hibernate builds
 * against this entity, Specification-based ones included - adding it again here would be a no-op
 * duplicate WHERE clause.
 */
public final class EmployeeSpecification {

    /** status="SEPARATED" - every terminal, no-longer-serving EmployeeStatus. See EmployeeReleaseService for what actually flips an employee into one of these. */
    private static final Set<String> SEPARATED_STATUSES = Set.of("RETIRED", "RESIGNED", "DECEASED", "TERMINATED");

    /** Statuses that can never be the subject of a new posting: the terminal SEPARATED set plus INACTIVE. */
    private static final Set<String> NOT_IN_SERVICE_STATUSES = Set.of("RETIRED", "RESIGNED", "DECEASED", "TERMINATED", "INACTIVE");

    private EmployeeSpecification() {
    }

    public static Specification<Employee> filterEmployees(String search, Long roId, Long designationId, Long departmentId,
                                                            EmploymentCategory employmentType, String status) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();

            if (search != null && !search.isBlank()) {
                String pattern = "%" + search.trim().toLowerCase() + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("employeeCode")), pattern),
                        cb.like(cb.lower(root.get("fullName")), pattern)));
            }
            if (roId != null) {
                predicates.add(cb.equal(root.get("regionalOffice").get("id"), roId));
            }
            if (designationId != null) {
                predicates.add(cb.equal(root.get("designation").get("id"), designationId));
            }
            if (departmentId != null) {
                predicates.add(cb.equal(root.get("department").get("id"), departmentId));
            }
            if (employmentType != null) {
                Subquery<Long> categorySubquery = query.subquery(Long.class);
                var categoryRoot = categorySubquery.from(EmployeeEmploymentCategory.class);
                categorySubquery.select(categoryRoot.get("id"))
                        .where(cb.equal(categoryRoot.get("employee"), root),
                                cb.equal(categoryRoot.get("employmentCategory"), employmentType));
                predicates.add(cb.exists(categorySubquery));
            }
            String statusFilter = (status != null ? status : "ACTIVE").toUpperCase();
            if (statusFilter.equals("ALL")) {
                // No status predicate - Employee's own @SQLRestriction("deleted_at IS NULL") is still the only implicit filter.
            } else if (statusFilter.equals("SEPARATED")) {
                predicates.add(cb.upper(root.get("status").as(String.class)).in(SEPARATED_STATUSES));
            } else {
                predicates.add(cb.equal(cb.upper(root.get("status").as(String.class)), statusFilter));
            }

            return cb.and(predicates.toArray(new Predicate[0]));
        };
    }

    /**
     * Post Management employee selector: employee code / name contains {@code text} (LIKE wildcards in the
     * user's text are escaped), in-service employees only unless {@code includeSeparated}, optionally restricted to active
     * holders of {@code functionalRoleCode} as of {@code asOf}. Exact employee-code hits sort first, then code.
     */
    public static Specification<Employee> lookup(String text, boolean includeSeparated,
                                                  String functionalRoleCode, LocalDate asOf) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            String lowered = text.trim().toLowerCase();
            String pattern = "%" + escapeLike(lowered) + "%";
            predicates.add(cb.or(
                    cb.like(cb.lower(root.get("employeeCode")), pattern, '!'),
                    cb.like(cb.lower(root.get("fullName")), pattern, '!')));
            if (!includeSeparated) {
                // In-service employees only (ACTIVE, ON_PROBATION, ON_LEAVE, SUSPENDED); a new joiner is ON_PROBATION.
                predicates.add(cb.not(cb.upper(root.get("status").as(String.class)).in(NOT_IN_SERVICE_STATUSES)));
            }
            if (functionalRoleCode != null) {
                Subquery<Long> roleSubquery = query.subquery(Long.class);
                var assignment = roleSubquery.from(EmployeeFunctionalRoleAssignment.class);
                roleSubquery.select(cb.literal(1L)).where(
                        cb.equal(assignment.get("employee"), root),
                        cb.equal(assignment.get("role").get("roleCode"), functionalRoleCode),
                        cb.isTrue(assignment.get("active")),
                        cb.lessThanOrEqualTo(assignment.<LocalDate>get("validFrom"), asOf),
                        cb.or(cb.isNull(assignment.get("validTo")),
                                cb.greaterThanOrEqualTo(assignment.<LocalDate>get("validTo"), asOf)));
                predicates.add(cb.exists(roleSubquery));
            }
            if (query.getResultType() != Long.class && query.getResultType() != long.class) {
                query.orderBy(
                        cb.asc(cb.selectCase().when(cb.equal(cb.lower(root.get("employeeCode")), lowered), 0).otherwise(1)),
                        cb.asc(root.get("employeeCode")));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };
    }

    /**
     * Office-access scope enforcement (VAPT VRA-H1): AllJci is a no-op (everyone's resolved office
     * is a subset of "everything"), Offices restricts to regionalOffice.id IN (...), and None
     * resolves to an always-false predicate - a caller with no office-scoped grant at all sees zero
     * rows rather than every row, failing closed rather than silently falling back to unrestricted.
     */
    public static Specification<Employee> officeScope(ScopedAccess access) {
        return (root, query, cb) -> {
            if (access instanceof ScopedAccess.AllJci) {
                return cb.conjunction();
            }
            if (access instanceof ScopedAccess.Offices offices) {
                return root.get("regionalOffice").get("id").in(offices.officeIds());
            }
            return cb.disjunction();
        };
    }

    /** Escapes LIKE wildcards with '!' so a user typing "%" or "_" matches literally. */
    public static String escapeLike(String value) {
        return value.replace("!", "!!").replace("%", "!%").replace("_", "!_");
    }
}
