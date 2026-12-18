package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.PostAuthorityType;
import in.gov.jci.hrms.exception.EmployeeNotFoundException;
import in.gov.jci.hrms.repository.EmployeeRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;

/**
 * Read-only APAR initiation defaults preview. EmployeeApar's frozen-snapshot model is untouched -
 * HR always confirms or overrides explicitly via {@link AparService#initiate}; this class only
 * suggests values for the initiation form. Every suggestion is diagnostic: a tier that cannot be
 * suggested is reported with a clear reason rather than silently guessed, and self-acceptance is
 * never suggested.
 *
 * <p>Sources, each already POST-08-correct at V147:
 * <ul>
 *   <li>reportingOfficer - the employee's immediate supervisor via the existing sanctioned-post
 *       reporting hierarchy ({@link SupervisorResolutionService}, whose own HOD shortcut already
 *       resolves through {@link PostAuthorityResolver}, never Functional Role).</li>
 *   <li>reviewingOfficer - the suggested reporting officer's own supervisor, one level further up
 *       the same hierarchy (the standard two-tier reporting/reviewing government-APAR pattern).</li>
 *   <li>acceptingAuthority - the employee's department HOD via {@link PostAuthorityResolver}
 *       directly (POST-08; never Functional Role, RBAC role membership, or a free-text title).</li>
 * </ul>
 */
@Service
@Transactional(readOnly = true)
public class AparAuthorityDefaultsService {

    private final EmployeeRepository employeeRepository;
    private final SupervisorResolutionService supervisorResolutionService;
    private final PostAuthorityResolver postAuthorityResolver;

    public AparAuthorityDefaultsService(EmployeeRepository employeeRepository,
                                         SupervisorResolutionService supervisorResolutionService,
                                         PostAuthorityResolver postAuthorityResolver) {
        this.employeeRepository = employeeRepository;
        this.supervisorResolutionService = supervisorResolutionService;
        this.postAuthorityResolver = postAuthorityResolver;
    }

    /** A single tier's suggestion; employeeId is null when nothing could be suggested (reasonCode/message explain why). */
    public record OfficerSuggestion(Long employeeId, String employeeCode, String employeeName, String reasonCode, String message) {
        public boolean isSuggested() {
            return employeeId != null;
        }
    }

    public record AparInitiationDefaults(Long employeeId, OfficerSuggestion reportingOfficer,
                                          OfficerSuggestion reviewingOfficer, OfficerSuggestion acceptingAuthority) {
    }

    public AparInitiationDefaults suggestDefaults(Long employeeId, LocalDate asOf) {
        Employee employee = employeeRepository.findById(employeeId)
                .orElseThrow(() -> new EmployeeNotFoundException(employeeId));
        LocalDate date = asOf != null ? asOf : LocalDate.now();

        OfficerSuggestion reporting = suggestReportingOfficer(employeeId,date);
        OfficerSuggestion reviewing = reporting.isSuggested()
                ? suggestReportingOfficer(reporting.employeeId(),date)
                : notAvailable("REPORTING_OFFICER_NOT_RESOLVED",
                        "A Reviewing Officer cannot be suggested until a Reporting Officer is resolved.");
        OfficerSuggestion accepting = suggestAcceptingAuthority(employee, date);

        return new AparInitiationDefaults(employeeId, reporting, reviewing, accepting);
    }

    private OfficerSuggestion suggestReportingOfficer(Long forEmployeeId,LocalDate date) {
        return supervisorResolutionService.resolveSupervisor(forEmployeeId,date)
                .map(r -> resolved(r.employee(), r.post()==null?"FUNCTIONAL_REPORTING_AUTHORITY":"POST_HIERARCHY",
                        "Resolved from the effective reporting authority or sanctioned-post hierarchy."))
                .orElseGet(() -> notAvailable("SUPERVISOR_NOT_RESOLVED",
                        "No supervisor could be resolved from the post-reporting hierarchy for this employee; HR must select one explicitly."));
    }

    private OfficerSuggestion suggestAcceptingAuthority(Employee employee, LocalDate asOf) {
        if (employee.getDepartment() == null) {
            return notAvailable("DEPARTMENT_NOT_RESOLVED", "Employee has no department; the HOD accepting authority cannot be resolved.");
        }
        PostAuthorityResolver.Resolution r = postAuthorityResolver.resolve(
                PostAuthorityType.HOD, PostAuthorityResolver.ScopeKey.department(employee.getDepartment().getId()), asOf);
        if (r.status() != PostAuthorityResolver.ResolutionStatus.RESOLVED) {
            return notAvailable(r.reasonCode(), r.message());
        }
        if (r.holder().getId().equals(employee.getId())) {
            return notAvailable("SELF_ACCEPTANCE_NOT_SUGGESTED",
                    "The employee themselves resolves as the department HOD; an accepting authority must be selected explicitly and is never auto-suggested as the employee's own case.");
        }
        return resolved(r.holder(), "POST_AUTHORITY_HOD", "Resolved via the POST-08 HOD authority configuration for the employee's department.");
    }

    private OfficerSuggestion resolved(Employee e, String reasonCode, String message) {
        return new OfficerSuggestion(e.getId(), e.getEmployeeCode(), e.getFullName(), reasonCode, message);
    }

    private OfficerSuggestion notAvailable(String reasonCode, String message) {
        return new OfficerSuggestion(null, null, null, reasonCode, message);
    }
}
