package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.AssignmentType;
import in.gov.jci.hrms.entity.EmployeeFunctionalRoleAssignment;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.PostAuthorityType;
import in.gov.jci.hrms.entity.PostIncumbency;
import in.gov.jci.hrms.entity.PostMaster;
import in.gov.jci.hrms.exception.PostAuthorityResolutionException;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.EmployeeFunctionalRoleAssignmentRepository;
import in.gov.jci.hrms.repository.PostIncumbencyRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Resolves who approves an employee's leave/tour requests (FR-DOA.5/6) by
 * walking the post-reporting hierarchy: find the employee's current post,
 * follow operational_reporting_post_id up until a post with an active
 * Substantive incumbent is found (skipping vacant posts along the way).
 *
 * The static-employee-reporting-link fallback named in FR-DOA.6 is not
 * implemented: Employee has no manager/reporting-line field, and adding
 * one wasn't part of the V6 migration this service was built against.
 * staticFallback() is a deliberate stub (always empty) rather than a
 * guess at that data model - wire it up once that field exists.
 *
 * PIMS/ALMS Functional & Statutory Role Management Subsystem: this is the
 * actual approver-resolution service behind both ATTENDANCE_REGULARIZATION
 * (AttendanceRegularizationService) and leave applications including
 * CASUAL_LEAVE (LeaveApplicationService) - DoaResolverService is a
 * different, unrelated resolver (PIMS ALMS Phase 2 Section 6's DOA circular
 * routing), not used by either of those two workflows. So the "route to the
 * designated HOD before falling back to the hierarchy walk" requirement
 * lives here: resolveSupervisor() first checks the applicant's department
 * for an effective POST-08 HOD authority configuration (PostAuthorityResolver
 * - never Functional Role, since V147/POST-08). Three outcomes:
 * <ul>
 *   <li>RESOLVED and not the applicant's own case - routes straight to that post's current
 *       incumbent.</li>
 *   <li>No HOD authority is configured for the department at all ({@link
 *       PostAuthorityResolver.Resolution#isNoConfiguration()}), or it is the applicant's own
 *       case - the shortcut simply does not apply here; falls through to the ordinary
 *       Substantive -&gt; Additional Charge post hierarchy walk, exactly as if POST-08 did not
 *       exist for this department.</li>
 *   <li>A HOD authority IS configured for the department but currently resolves to nothing
 *       usable - VACANT with a configuration on record ({@link
 *       PostAuthorityResolver#REASON_NO_ELIGIBLE_INCUMBENT}) or AMBIGUOUS - fails closed with
 *       {@link PostAuthorityResolutionException} instead. Once HR has taken over routing for a
 *       department, a broken configuration must block and be fixed, never silently fall back to
 *       the hierarchy walk.</li>
 * </ul>
 */
@Service
@Transactional(readOnly = true)
public class SupervisorResolutionService {

    private static final int MAX_HIERARCHY_DEPTH = 20;

    private final PostIncumbencyRepository postIncumbencyRepository;
    private final EmployeeRepository employeeRepository;
    private final EmployeeFunctionalRoleAssignmentRepository functionalRoleAssignments;
    private final PostAuthorityResolver postAuthorityResolver;
    private ReportingAuthorityService reportingAuthorityService;
    private ExternalOfficerChargeEligibility chargeEligibility;
    @org.springframework.beans.factory.annotation.Autowired
    public void setChargeEligibility(ExternalOfficerChargeEligibility service) { this.chargeEligibility=service; }

    @org.springframework.beans.factory.annotation.Autowired
    public void setReportingAuthorityService(ReportingAuthorityService service) { this.reportingAuthorityService=service; }

    public SupervisorResolutionService(PostIncumbencyRepository postIncumbencyRepository,
                                        EmployeeRepository employeeRepository,
                                        EmployeeFunctionalRoleAssignmentRepository functionalRoleAssignments,
                                        PostAuthorityResolver postAuthorityResolver) {
        this.postIncumbencyRepository = postIncumbencyRepository;
        this.employeeRepository = employeeRepository;
        this.functionalRoleAssignments = functionalRoleAssignments;
        this.postAuthorityResolver = postAuthorityResolver;
    }

    public record SupervisorResolution(Employee employee, PostMaster post) {
    }

    public Optional<SupervisorResolution> resolveSupervisor(Long employeeId) {
        return resolveSupervisor(employeeId, LocalDate.now(java.time.ZoneId.of("Asia/Kolkata")));
    }

    public Optional<SupervisorResolution> resolveSupervisor(Long employeeId, LocalDate on) {
        if (reportingAuthorityService != null) {
            var configured = reportingAuthorityService.resolve(employeeId,on);
            if(configured.isPresent()) return configured;
        }
        Optional<SupervisorResolution> cvo = resolveCvoForVigilance(employeeId,on);
        if (cvo.isPresent()) {
            return cvo;
        }
        Optional<SupervisorResolution> postHod = resolvePostHod(employeeId,on);
        if (postHod.isPresent()) {
            return postHod;
        }

        Optional<PostMaster> currentPost = currentPost(employeeId);
        if (currentPost.isEmpty()) {
            return staticFallback(employeeId);
        }

        PostMaster post = currentPost.get();
        Set<Long> visited = new HashSet<>();
        visited.add(post.getId());

        for (int depth = 0; depth < MAX_HIERARCHY_DEPTH; depth++) {
            PostMaster reportingPost = post.getOperationalReportingPost();
            if (reportingPost == null || !visited.add(reportingPost.getId())) {
                // Top of the hierarchy, or a cycle in the reporting data - stop either way.
                break;
            }

            Optional<PostIncumbency> incumbency = activeSubstantiveIncumbency(reportingPost.getId());
            if (incumbency.isPresent()) {
                return Optional.of(new SupervisorResolution(incumbency.get().getEmployee(), reportingPost));
            }
            post = reportingPost;
        }

        return staticFallback(employeeId);
    }

    /**
     * Regularization requests from Vigilance route to the effective CVO functional-role holder.
     * HoDs remain post-master authorities; CVO is deliberately not represented as a sanctioned
     * post. A missing or ambiguous CVO assignment fails closed instead of falling back to a HoD.
     */
    private Optional<SupervisorResolution> resolveCvoForVigilance(Long employeeId,LocalDate on) {
        Employee applicant = employeeRepository.findById(employeeId).orElse(null);
        if (applicant == null || applicant.getDepartment() == null || !isVigilance(applicant.getDepartment().getName())) {
            return Optional.empty();
        }

        Map<Long, Employee> holders = new LinkedHashMap<>();
        var effective=functionalRoleAssignments.findActiveByRoleCode("CHIEF_VIGILANCE_OFFICER",on);
        if(effective.isEmpty() && on.isBefore(ExternalOfficerService.today())) effective=functionalRoleAssignments.findEffectiveByRoleCode("CHIEF_VIGILANCE_OFFICER",on);
        for (EmployeeFunctionalRoleAssignment assignment : effective) {
            if (assignment.getRole().isActive() && assignment.getEmployee().getStatus() == in.gov.jci.hrms.entity.EmployeeStatus.ACTIVE
                    && (chargeEligibility!=null?chargeEligibility.eligible(assignment.getEmployee(),on):!assignment.getEmployee().isExternalOfficer() || assignment.getEmployee().hasActiveExternalCharge(on))) {
                holders.putIfAbsent(assignment.getEmployee().getId(), assignment.getEmployee());
            }
        }
        if (holders.isEmpty()) {
            throw new PostAuthorityResolutionException("CVO_NOT_CONFIGURED", "Vigilance regularization requires one active CVO functional-role assignment");
        }
        if (holders.size() != 1) {
            throw new PostAuthorityResolutionException("CVO_AMBIGUOUS", "Vigilance regularization requires exactly one active CVO functional-role assignment");
        }
        Employee cvo = holders.values().iterator().next();
        if (cvo.getId().equals(employeeId)) {
            // A CVO's own case follows the normal reporting hierarchy; self-approval is never allowed.
            return Optional.empty();
        }
        return Optional.of(new SupervisorResolution(cvo, null));
    }

    private static boolean isVigilance(String departmentName) {
        return departmentName != null && departmentName.toLowerCase(Locale.ROOT).contains("vigilance");
    }

    /**
     * The applicant's own department's effective POST-08 HOD authority, if resolvable - excluding
     * the applicant themselves (an HOD's own regularization/leave request must not "route to"
     * themselves; it falls through to the ordinary hierarchy walk instead). Never Functional Role
     * (V147/POST-08 - see PostAuthorityResolver).
     *
     * <p>Safe-fallback rule: only a genuinely unconfigured department ({@link
     * PostAuthorityResolver.Resolution#isNoConfiguration()}) falls through to the hierarchy walk -
     * that is "HR has not taken over routing for this department yet," a normal state. A department
     * that IS configured but currently resolves to nothing usable (VACANT-with-configuration or
     * AMBIGUOUS) fails closed instead: see the class javadoc.
     */
    private Optional<SupervisorResolution> resolvePostHod(Long employeeId,LocalDate on) {
        Employee applicant = employeeRepository.findById(employeeId).orElse(null);
        if (applicant == null || applicant.getDepartment() == null) {
            return Optional.empty();
        }

        PostAuthorityResolver.Resolution resolution = postAuthorityResolver.resolve(
                PostAuthorityType.HOD,
                PostAuthorityResolver.ScopeKey.department(applicant.getDepartment().getId()),
                on);

        if (resolution.status() == PostAuthorityResolver.ResolutionStatus.RESOLVED) {
            if (resolution.holder().getId().equals(employeeId)) {
                return Optional.empty(); // the HoD's own case: fall through to the hierarchy walk.
            }
            return Optional.of(new SupervisorResolution(resolution.holder(), resolution.post()));
        }

        if (resolution.isNoConfiguration()) {
            return Optional.empty(); // legitimately unconfigured department: the shortcut does not apply.
        }

        // Configured-but-VACANT or AMBIGUOUS: fail closed, never silently fall through.
        throw new PostAuthorityResolutionException(resolution.reasonCode(), resolution.message());
    }

    private Optional<PostMaster> currentPost(Long employeeId) {
        List<PostIncumbency> active = postIncumbencyRepository.findByEmployeeIdAndActiveTrue(employeeId);
        return active.stream()
                .filter(incumbency -> incumbency.getAssignmentType() == AssignmentType.SUBSTANTIVE)
                .findFirst()
                .or(() -> active.stream().findFirst())
                .map(PostIncumbency::getPost);
    }

    private Optional<PostIncumbency> activeSubstantiveIncumbency(Long postId) {
        return postIncumbencyRepository.findByPostIdAndActiveTrue(postId).stream()
                .filter(incumbency -> incumbency.getAssignmentType() == AssignmentType.SUBSTANTIVE)
                .findFirst();
    }

    private Optional<SupervisorResolution> staticFallback(Long employeeId) {
        return Optional.empty();
    }
}
