package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.EmployeeFunctionalRoleAssignmentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Competent authority of a monthly late-attendance condonation case - DATABASE DRIVEN, never a
 * hard-coded employee. Separate from the Leave sanction-authority engine (which is untouched).
 * HOD and REGIONAL_MANAGER are resolved via PostAuthorityResolver (POST-08 post-authority
 * configuration + effective incumbency), never Functional Role. CVO and GM_OPERATIONS_MARKETING
 * stay on the existing Functional Role mechanism - they are not POST-08 authority types.
 *
 *  - Head Office employee            -> HoD of the employee's department (POST-08 HOD, department-scoped)
 *  - Head Office, Vigilance          -> CVO (functional charge CHIEF_VIGILANCE_OFFICER - never a fake sanctioned post)
 *  - Field / Region / DPC employee   -> Regional Manager of the controlling regional office (POST-08 REGIONAL_MANAGER, office-scoped)
 *  - Regional Manager's own case     -> the HoD (Operations / Marketing): the single GM_OPERATIONS_MARKETING holder, else the single HoD of an Operations /
 *                                       Marketing department; anything else is AMBIGUOUS and fails closed (unchanged, Functional-Role based)
 *  - CVO's own case                  -> the CVO (a designated HoD for this purpose: same self-approval exception as a HoD)
 *  - HoD's own case                  -> the same HoD (explicit JCI exception; with the CVO's, the ONLY case where the authority may be the employee - never a Regional Manager)
 * Every unresolved or ambiguous mapping fails closed with a controlled {@link RoutingException}.
 */
@Service
@Transactional(readOnly = true, noRollbackFor = BusinessRuleViolationException.class)   // a controlled routing error is a result, not a reason to poison the caller's transaction
public class LateCondonationAuthorityResolver {
    public static final String ROLE_HOD = "HOD", ROLE_CVO = "CHIEF_VIGILANCE_OFFICER", ROLE_RM = "REGIONAL_MANAGER", ROLE_GM_OPS_MKT = "GM_OPERATIONS_MARKETING";

    public record Resolved(LateCondonationBatch.Type type, Employee authority, String roleCode, String rule, String scope) { }

    public static class RoutingException extends BusinessRuleViolationException {
        private final String code;
        public RoutingException(String code, String message) { super(code + ": " + message); this.code = code; }
        public String code() { return code; }
    }

    private final EmployeeFunctionalRoleAssignmentRepository roles;
    private final PostAuthorityResolver postAuthorityResolver;

    public LateCondonationAuthorityResolver(EmployeeFunctionalRoleAssignmentRepository roles, PostAuthorityResolver postAuthorityResolver) {
        this.roles = roles; this.postAuthorityResolver = postAuthorityResolver;
    }

    public Resolved resolve(Employee e, LocalDate on) {
        RegionalOffice ro = e.getRegionalOffice();
        DepartmentalPurchaseCentre dpc = e.getDepartmentalPurchaseCentre();
        RegionalOffice controlling = dpc != null ? dpc.getRegionalOffice() : ro;
        if (controlling == null) throw new RoutingException("POSTING_NOT_RESOLVED", "Employee " + e.getEmployeeCode() + " has no current Place of Posting (RO / HO / DPC).");
        boolean headOffice = dpc == null && ro != null && ro.getOfficeType() == OfficeType.HEAD_OFFICE;

        // Is e themselves the currently-resolved Regional Manager of their own controlling office?
        boolean regionalManager = false;
        if (!headOffice) {
            PostAuthorityResolver.Resolution ownOfficeRm = postAuthorityResolver.resolve(
                    PostAuthorityType.REGIONAL_MANAGER, PostAuthorityResolver.ScopeKey.regionalOffice(controlling.getId()), on);
            regionalManager = ownOfficeRm.isResolved() && e.getId().equals(ownOfficeRm.holder().getId());
        }
        if (regionalManager) return regionalManagerOwnCase(e, on);

        if (headOffice) {
            Department d = e.getDepartment();
            if (d == null) throw new RoutingException("DEPARTMENT_NOT_RESOLVED", "Head Office employee " + e.getEmployeeCode() + " has no Department.");
            boolean holdsCvoCharge = roles.findActiveByEmployeeId(e.getId(), on).stream().anyMatch(a -> a.getRole().isActive() && ROLE_CVO.equals(a.getRole().getRoleCode()));
            if (isVigilance(d) || holdsCvoCharge) {
                Employee cvo = single(roles.findActiveByRoleCode(ROLE_CVO, on), ROLE_CVO, "CVO functional charge");
                // JCI rule: the CVO is a HoD for condonation governance, so the CVO's own case is the designated-HoD self-approval exception (batch type HOD - the only type a self-decision is allowed for).
                if (cvo.getId().equals(e.getId())) return new Resolved(LateCondonationBatch.Type.HOD, cvo, ROLE_CVO, "CVO's own case -> CVO self-approval (CVO is a designated HoD)", "Vigilance");
                return new Resolved(LateCondonationBatch.Type.CVO, cvo, ROLE_CVO, "Head Office Vigilance -> CVO (functional charge)", "Vigilance");
            }
            Employee hod = resolvePostAuthority(PostAuthorityType.HOD, PostAuthorityResolver.ScopeKey.department(d.getId()), on, "HoD of " + d.getName());
            String rule = hod.getId().equals(e.getId()) ? "Head Office -> HoD of own Department (designated HoD's own case)" : "Head Office -> HoD of Department";
            return new Resolved(LateCondonationBatch.Type.HOD, hod, ROLE_HOD, rule, d.getName());
        }
        Employee rm = resolvePostAuthority(PostAuthorityType.REGIONAL_MANAGER, PostAuthorityResolver.ScopeKey.regionalOffice(controlling.getId()), on, "Regional Manager of " + controlling.getName());
        return new Resolved(LateCondonationBatch.Type.REGIONAL_MANAGER, rm, ROLE_RM, "Field / Region / DPC -> Regional Manager of controlling office", controlling.getName());
    }

    /** POST-08 bridge: fails closed with the same RoutingException codes/contract as the Functional-Role "single(...)" helper below. */
    private Employee resolvePostAuthority(PostAuthorityType type, PostAuthorityResolver.ScopeKey scope, LocalDate on, String what) {
        PostAuthorityResolver.Resolution r = postAuthorityResolver.resolve(type, scope, on);
        if (r.status() == PostAuthorityResolver.ResolutionStatus.VACANT) throw new RoutingException("AUTHORITY_NOT_CONFIGURED", "No effective active holder is assigned for " + what + " (" + type + ").");
        if (r.status() == PostAuthorityResolver.ResolutionStatus.AMBIGUOUS) throw new RoutingException("AUTHORITY_AMBIGUOUS", "More than one effective holder is assigned for " + what + " (" + type + "); the routing cannot be determined.");
        return r.holder();
    }

    private Resolved regionalManagerOwnCase(Employee e, LocalDate on) {
        List<EmployeeFunctionalRoleAssignment> gm = roles.findActiveByRoleCode(ROLE_GM_OPS_MKT, on);
        Employee authority; String role;
        if (!activeHolders(gm).isEmpty()) {
            authority = single(gm, ROLE_GM_OPS_MKT, "HoD (Operations / Marketing)"); role = ROLE_GM_OPS_MKT;
        } else {
            List<EmployeeFunctionalRoleAssignment> opsMkt = roles.findActiveByRoleCode(ROLE_HOD, on).stream()
                    .filter(a -> a.getDepartment() != null && isOperationsOrMarketing(a.getDepartment())).toList();
            authority = single(opsMkt, ROLE_HOD, "HoD (Operations / Marketing)"); role = ROLE_HOD;
        }
        if (authority.getId().equals(e.getId())) throw new RoutingException("RM_SELF_CASE_NOT_ALLOWED", "A Regional Manager cannot decide their own case and no other HoD (Operations / Marketing) is resolved.");
        return new Resolved(LateCondonationBatch.Type.HOD_OPERATIONS_MARKETING, authority, role, "Regional Manager's own case -> HoD (Operations / Marketing)", "Regional Manager cases");
    }

    private Map<Long, Employee> activeHolders(List<EmployeeFunctionalRoleAssignment> assignments) {
        Map<Long, Employee> holders = new LinkedHashMap<>();
        for (EmployeeFunctionalRoleAssignment a : assignments) {
            if (a.getRole().isActive() && a.getEmployee().getStatus() == EmployeeStatus.ACTIVE
                    && (!a.getEmployee().isExternalOfficer() || a.getEmployee().hasActiveExternalCharge(ExternalOfficerService.today()))) holders.putIfAbsent(a.getEmployee().getId(), a.getEmployee());
        }
        return holders;
    }

    private Employee single(List<EmployeeFunctionalRoleAssignment> assignments, String role, String what) {
        Map<Long, Employee> holders = activeHolders(assignments);
        if (holders.isEmpty()) throw new RoutingException("AUTHORITY_NOT_CONFIGURED", "No effective active holder is assigned for " + what + " (" + role + ").");
        if (holders.size() > 1) throw new RoutingException("AUTHORITY_AMBIGUOUS", "More than one effective holder is assigned for " + what + " (" + role + "); the routing cannot be determined.");
        return holders.values().iterator().next();
    }

    static boolean isVigilance(Department d) {
        return "VIGILANCE".equals(upper(d.getCode())) || "VIGILANCE".equals(upper(d.getName()));
    }

    static boolean isOperationsOrMarketing(Department d) {
        String n = upper(d.getName()), c = upper(d.getCode());
        return n.contains("OPERATION") || n.contains("MARKETING") || "OPS".equals(c) || "MKT".equals(c) || c.contains("OPERATION") || c.contains("MARKETING");
    }

    private static String upper(String s) { return s == null ? "" : s.trim().toUpperCase(Locale.ROOT); }
}
