package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.PimsDataVerificationDtos.*;
import in.gov.jci.hrms.entity.PimsVerificationDomain;
import in.gov.jci.hrms.entity.PimsVerificationState;
import in.gov.jci.hrms.entity.UserRoleAssignment;
import in.gov.jci.hrms.repository.PimsVerificationDomainConfigRepository;
import in.gov.jci.hrms.repository.UserRoleAssignmentRepository;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Scoped worklist and dashboard for the PIMS Data Verification workspace. Personnel scope is applied in SQL from the caller's DB-backed
 * PIMS_DATA_VERIFY_VIEW grants - rows outside scope are never fetched (never filtered client-side). SELF, OFFICE, HO and ALL_JCI are resolved
 * against Employee.ro_id / ro_master.office_type exactly as RbacSecurity does; REGION has no backing entity and FAILS CLOSED (grants nothing).
 */
@Service
@Transactional(readOnly = true)
public class PimsVerificationDashboardService {

    private final NamedParameterJdbcTemplate jdbc;
    private final UserRoleAssignmentRepository assignments;
    private final PimsVerificationDomainConfigRepository configs;
    private final PimsVerificationAccess access;

    public PimsVerificationDashboardService(NamedParameterJdbcTemplate jdbc, UserRoleAssignmentRepository assignments,
                                            PimsVerificationDomainConfigRepository configs, PimsVerificationAccess access) {
        this.jdbc = jdbc; this.assignments = assignments; this.configs = configs; this.access = access;
    }

    /** SQL predicate over aliases e (employees) and ro (ro_master) plus its bind values. */
    record Scope(String sql, MapSqlParameterSource params) {
    }

    Scope scope(Authentication authentication) {
        Long actor = access.requireActor(authentication);
        List<UserRoleAssignment> grants = assignments.findActiveAssignmentsGrantingPermission(actor, PimsVerificationAccess.VIEW);
        List<String> clauses = new ArrayList<>();
        MapSqlParameterSource params = new MapSqlParameterSource();
        List<Long> officeIds = new ArrayList<>();
        for (UserRoleAssignment grant : grants) {
            switch (grant.getScopeType()) {
                case ALL_JCI -> { return new Scope("TRUE", params); }
                case OFFICE -> { if (grant.getScopeValue() != null) officeIds.add(grant.getScopeValue()); }
                case HO -> clauses.add("ro.office_type = 'HEAD_OFFICE'");
                case SELF -> { clauses.add("e.id = :scopeSelf"); params.addValue("scopeSelf", actor); }
                case REGION -> { /* unresolved organisational entity: fail closed - contributes nothing */ }
            }
        }
        if (!officeIds.isEmpty()) {
            clauses.add("e.ro_id IN (:scopeOffices)");
            params.addValue("scopeOffices", officeIds);
        }
        if (clauses.isEmpty()) {
            throw new AccessDeniedException("No authorised personnel scope for PIMS data verification");
        }
        return new Scope("(" + String.join(" OR ", clauses) + ")", params);
    }

    public record WorklistFilter(String query, Long officeId, PimsVerificationDomain domain, PimsVerificationState state, String exceptionState, Integer minAgeingDays) {
    }

    public WorklistPage worklist(Authentication authentication, WorklistFilter filter, int page, int size) {
        Scope scope = scope(authentication);
        MapSqlParameterSource params = scope.params();
        List<String> where = new ArrayList<>(List.of("e.deleted_at IS NULL", scope.sql()));
        if (filter.query() != null && !filter.query().isBlank()) {
            where.add("(e.employee_code ILIKE :q ESCAPE '\\' OR concat_ws(' ', e.first_name, e.middle_name, e.last_name) ILIKE :q ESCAPE '\\')");
            params.addValue("q", "%" + filter.query().trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%");
        }
        if (filter.officeId() != null) {
            where.add("e.ro_id = :officeId");
            params.addValue("officeId", filter.officeId());
        }
        if (filter.state() != null) {
            if (filter.domain() != null) {
                params.addValue("fDomain", filter.domain().name());
                String exists = "EXISTS (SELECT 1 FROM pims_domain_verifications x WHERE x.employee_id = e.id AND x.domain = :fDomain";
                where.add(filter.state() == PimsVerificationState.PENDING ? "NOT " + exists + ")"
                        : exists + " AND x.state = '" + filter.state().name() + "')");
            } else if (filter.state() == PimsVerificationState.IN_PROGRESS) {
                where.add("COALESCE(dv.in_progress, 0) > 0");
            } else if (filter.state() == PimsVerificationState.VERIFIED_LOCKED) {
                where.add("COALESCE(dv.locked, 0) > 0");
            } else {
                where.add("COALESCE(dv.in_progress, 0) + COALESCE(dv.locked, 0) = 0");
            }
        }
        if ("HAS_OPEN".equals(filter.exceptionState())) {
            where.add("COALESCE(iss.open_issues, 0) > 0");
        } else if ("NONE".equals(filter.exceptionState())) {
            where.add("COALESCE(iss.open_issues, 0) = 0");
        }
        if (filter.minAgeingDays() != null && filter.minAgeingDays() > 0) {
            where.add("COALESCE(dv.in_progress, 0) > 0 AND dv.first_started <= now() - make_interval(days => :minAge)");
            params.addValue("minAge", filter.minAgeingDays());
        }
        int activeDomains = Math.max(1, (int) configs.findAll().stream().filter(c -> c.isActive()).count());
        int safeSize = Math.min(Math.max(size, 1), 100);
        int safePage = Math.max(page, 0);
        params.addValue("limit", safeSize).addValue("offset", (long) safePage * safeSize);
        String from = " FROM employees e LEFT JOIN ro_master ro ON ro.id = e.ro_id"
                + " LEFT JOIN (SELECT employee_id, count(*) FILTER (WHERE state = 'IN_PROGRESS') AS in_progress, count(*) FILTER (WHERE state = 'VERIFIED_LOCKED') AS locked,"
                + " max(last_activity_at) AS last_activity, min(started_at) AS first_started FROM pims_domain_verifications GROUP BY employee_id) dv ON dv.employee_id = e.id"
                + " LEFT JOIN (SELECT employee_id, count(*) AS open_issues FROM pims_verification_issues WHERE status = 'OPEN' GROUP BY employee_id) iss ON iss.employee_id = e.id"
                + " WHERE " + String.join(" AND ", where);
        Long total = jdbc.queryForObject("SELECT count(*)" + from, params, Long.class);
        List<WorklistRow> rows = jdbc.query("SELECT e.id, e.employee_code, concat_ws(' ', e.first_name, e.middle_name, e.last_name) AS full_name, ro.ro_name AS office_name, e.status AS emp_status,"
                + " COALESCE(dv.in_progress, 0) AS in_progress, COALESCE(dv.locked, 0) AS locked, COALESCE(iss.open_issues, 0) AS open_issues, dv.last_activity, dv.first_started"
                + from + " ORDER BY e.employee_code LIMIT :limit OFFSET :offset", params, (rs, i) -> {
            int inProgress = rs.getInt("in_progress");
            int locked = rs.getInt("locked");
            Timestamp last = rs.getTimestamp("last_activity");
            Timestamp first = rs.getTimestamp("first_started");
            PimsVerificationState overall = locked >= activeDomains ? PimsVerificationState.VERIFIED_LOCKED
                    : (inProgress + locked > 0 ? PimsVerificationState.IN_PROGRESS : PimsVerificationState.PENDING);
            long ageing = first != null && overall == PimsVerificationState.IN_PROGRESS ? ChronoUnit.DAYS.between(first.toInstant(), Instant.now()) : 0;
            return new WorklistRow(rs.getLong("id"), rs.getString("employee_code"), rs.getString("full_name"), rs.getString("office_name"), rs.getString("emp_status"),
                    Math.max(0, activeDomains - inProgress - locked), inProgress, locked, rs.getInt("open_issues"), last == null ? null : last.toInstant(), ageing, overall);
        });
        return new WorklistPage(rows, total == null ? 0 : total, safePage, safeSize);
    }

    public DashboardView dashboard(Authentication authentication) {
        Scope scope = scope(authentication);
        MapSqlParameterSource p = scope.params();
        String empBase = " FROM employees e LEFT JOIN ro_master ro ON ro.id = e.ro_id WHERE e.deleted_at IS NULL AND " + scope.sql();
        String dvBase = " FROM pims_domain_verifications dv JOIN employees e ON e.id = dv.employee_id LEFT JOIN ro_master ro ON ro.id = e.ro_id WHERE e.deleted_at IS NULL AND " + scope.sql();
        List<PimsVerificationDomain> activeDomains = configs.findAll().stream().filter(c -> c.isActive()).map(c -> c.getDomain()).sorted().toList();
        p.addValue("activeDomains", Math.max(1, activeDomains.size()));

        long total = nz(jdbc.queryForObject("SELECT count(*)" + empBase, p, Long.class));

        Map<String, long[]> byDomain = jdbc.query("SELECT dv.domain AS d, count(*) FILTER (WHERE dv.state = 'IN_PROGRESS') AS ip, count(*) FILTER (WHERE dv.state = 'VERIFIED_LOCKED') AS lk" + dvBase + " GROUP BY dv.domain",
                p, rs -> {
                    Map<String, long[]> m = new java.util.HashMap<>();
                    while (rs.next()) m.put(rs.getString("d"), new long[]{rs.getLong("ip"), rs.getLong("lk")});
                    return m;
                });
        List<DomainProgress> domainProgress = activeDomains.stream().map(d -> {
            long[] v = byDomain.getOrDefault(d.name(), new long[]{0, 0});
            return new DomainProgress(d, d.label(), Math.max(0, total - v[0] - v[1]), v[0], v[1]);
        }).toList();

        long anyRow = nz(jdbc.queryForObject("SELECT count(DISTINCT dv.employee_id)" + dvBase, p, Long.class));
        long fullyLocked = nz(jdbc.queryForObject("SELECT count(*) FROM (SELECT dv.employee_id" + dvBase + " AND dv.state = 'VERIFIED_LOCKED' GROUP BY dv.employee_id HAVING count(*) >= :activeDomains) t", p, Long.class));
        EmployeeStateCounts states = new EmployeeStateCounts(Math.max(0, total - anyRow), Math.max(0, anyRow - fullyLocked), fullyLocked);

        String issueBase = " FROM pims_verification_issues i JOIN employees e ON e.id = i.employee_id LEFT JOIN ro_master ro ON ro.id = e.ro_id WHERE e.deleted_at IS NULL AND i.status = 'OPEN' AND " + scope.sql();
        long hr = nz(jdbc.queryForObject("SELECT count(*)" + issueBase + " AND i.source = 'HR_REVIEW'", p, Long.class));
        long emp = nz(jdbc.queryForObject("SELECT count(*)" + issueBase + " AND i.source = 'EMPLOYEE_DISCREPANCY'", p, Long.class));
        long affected = nz(jdbc.queryForObject("SELECT count(DISTINCT i.employee_id)" + issueBase, p, Long.class));
        ExceptionSummary exceptions = new ExceptionSummary(hr + emp, affected, hr, emp);

        long started = nz(jdbc.queryForObject("SELECT count(*)" + dvBase, p, Long.class));
        long withEvidence = nz(jdbc.queryForObject("SELECT count(*)" + dvBase + " AND EXISTS (SELECT 1 FROM pims_verification_evidence_links l WHERE l.verification_id = dv.id AND l.unlinked_at IS NULL)", p, Long.class));

        String docBase = " FROM employee_documents d JOIN employees e ON e.id = d.employee_id LEFT JOIN ro_master ro ON ro.id = e.ro_id WHERE e.deleted_at IS NULL AND d.superseded_at IS NULL AND " + scope.sql();
        DocumentDigitisation digitisation = jdbc.queryForObject("SELECT count(DISTINCT d.employee_id) AS emps, count(*) AS docs, count(*) FILTER (WHERE d.verification_status = 'VERIFIED') AS ver,"
                + " count(*) FILTER (WHERE d.verification_status = 'PENDING') AS pen, count(*) FILTER (WHERE d.verification_status = 'REJECTED') AS rej" + docBase, p,
                (rs, i) -> new DocumentDigitisation(total, rs.getLong("emps"), rs.getLong("docs"), rs.getLong("ver"), rs.getLong("pen"), rs.getLong("rej")));

        Map<java.time.LocalDate, long[]> dayMap = new java.util.TreeMap<>();
        jdbc.query("SELECT (dv.started_at AT TIME ZONE 'UTC')::date AS d, count(*) AS c" + dvBase + " AND dv.started_at >= now() - interval '30 days' GROUP BY 1", p,
                rs -> { dayMap.computeIfAbsent(rs.getDate("d").toLocalDate(), k -> new long[2])[0] = rs.getLong("c"); });
        jdbc.query("SELECT (dv.verified_at AT TIME ZONE 'UTC')::date AS d, count(*) AS c" + dvBase + " AND dv.state = 'VERIFIED_LOCKED' AND dv.verified_at >= now() - interval '30 days' GROUP BY 1", p,
                rs -> { dayMap.computeIfAbsent(rs.getDate("d").toLocalDate(), k -> new long[2])[1] = rs.getLong("c"); });
        List<DailyPoint> daily = dayMap.entrySet().stream().map(en -> new DailyPoint(en.getKey(), en.getValue()[0], en.getValue()[1])).collect(Collectors.toList());

        List<AgeingBucket> ageing = jdbc.query("SELECT CASE WHEN a <= 7 THEN '0-7 days' WHEN a <= 30 THEN '8-30 days' WHEN a <= 90 THEN '31-90 days' ELSE 'Over 90 days' END AS b, count(*) AS c"
                + " FROM (SELECT extract(day from now() - dv.started_at) AS a" + dvBase + " AND dv.state = 'IN_PROGRESS') t GROUP BY 1 ORDER BY min(a)", p,
                (rs, i) -> new AgeingBucket(rs.getString("b"), rs.getLong("c")));

        List<VerifierStat> processing = jdbc.query("SELECT dv.verified_by AS vid, concat_ws(' ', v.first_name, v.last_name) AS vname, count(*) AS c" + dvBase.replace("WHERE e.deleted_at", "JOIN employees v ON v.id = dv.verified_by WHERE e.deleted_at")
                + " AND dv.state = 'VERIFIED_LOCKED' AND dv.verified_at >= now() - interval '30 days' GROUP BY dv.verified_by, v.first_name, v.last_name ORDER BY c DESC", p,
                (rs, i) -> new VerifierStat(rs.getLong("vid"), rs.getString("vname"), rs.getLong("c")));

        return new DashboardView(total, states, domainProgress, exceptions, new EvidenceCoverage(started, withEvidence), digitisation, daily, ageing, processing);
    }

    private static long nz(Long v) {
        return v == null ? 0 : v;
    }
}
