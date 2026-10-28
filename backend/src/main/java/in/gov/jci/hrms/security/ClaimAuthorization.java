package in.gov.jci.hrms.security;

import in.gov.jci.hrms.entity.EmployeeCeaClaim;
import in.gov.jci.hrms.entity.MedicalClaim;
import in.gov.jci.hrms.entity.ClaimSupplementaryBill;
import in.gov.jci.hrms.repository.ClaimSupplementaryBillRepository;
import in.gov.jci.hrms.repository.EmployeeCeaClaimRepository;
import in.gov.jci.hrms.repository.MedicalClaimRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.MedicalClaimItemRepository;
import in.gov.jci.hrms.service.MedicalClaimAuthorityGateService;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import jakarta.persistence.criteria.JoinType;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;

/** Permission and office scope must come from the SAME grant; a broad unrelated role is insufficient. */
@Component("claimAuthorization")
@Transactional(readOnly = true)
public class ClaimAuthorization {
    public static final String[] MEDICAL_REVIEW = {RbacPermission.MEDICAL_CLAIM_BILL_SECTION_VIEW,
            RbacPermission.MEDICAL_CLAIM_FINANCE_VIEW};
    public static final String[] CEA_REVIEW = {RbacPermission.CEA_HR_VIEW, RbacPermission.CEA_FINANCE_VIEW,
            RbacPermission.CEA_REGISTER_VIEW};
    private final RbacSecurity rbac;
    private final MedicalClaimRepository medicalClaims;
    private final EmployeeCeaClaimRepository ceaClaims;
    private final EmployeeRepository employees;
    private final MedicalClaimAuthorityGateService authorityGate;
    private final MedicalClaimItemRepository legacyItems;
    private final ClaimSupplementaryBillRepository supplementaryBills;

    public ClaimAuthorization(RbacSecurity rbac, MedicalClaimRepository medicalClaims,
                              EmployeeCeaClaimRepository ceaClaims, EmployeeRepository employees,
                              MedicalClaimAuthorityGateService authorityGate, MedicalClaimItemRepository legacyItems,
                              ClaimSupplementaryBillRepository supplementaryBills) {
        this.rbac = rbac;
        this.medicalClaims = medicalClaims;
        this.ceaClaims = ceaClaims;
        this.employees = employees;
        this.authorityGate = authorityGate;
        this.legacyItems = legacyItems;
        this.supplementaryBills = supplementaryBills;
    }

    public boolean supplementaryBill(Authentication auth, Long id, String permission) {
        return supplementaryBills.findById(id).map(b -> permits(auth, b.getEmployee().getId(), permission)).orElse(false);
    }

    public Specification<ClaimSupplementaryBill> supplementaryScope(Authentication auth, String... permissions) {
        return scope(auth, permissions);
    }

    public boolean portal(Authentication auth, String employeeCode) {
        return employees.findByEmployeeCode(employeeCode)
                .map(e -> self(auth, e.getId(), RbacPermission.MEDICAL_CLAIM_SUBMIT)).orElse(false);
    }

    public boolean self(Authentication auth, Long employeeId, String permission) {
        return employeeId != null && employeeId.equals(SecurityUtils.currentEmployeeId(auth))
                && rbac.hasPermissionInScope(auth, permission, employeeId);
    }

    public boolean medical(Authentication auth, Long claimId, String... permissions) {
        return medicalClaims.findById(claimId).map(c -> permits(auth, c.getEmployee().getId(), permissions)).orElse(false);
    }

    public boolean medicalOwned(Authentication auth, Long claimId) {
        return medicalClaims.findById(claimId)
                .map(c -> self(auth, c.getEmployee().getId(), RbacPermission.MEDICAL_CLAIM_SUBMIT)).orElse(false);
    }

    public boolean legacyOwned(Authentication auth, Long claimId) {
        return legacyClaim(claimId) && medicalOwned(auth, claimId);
    }

    public boolean legacyAction(Authentication auth, Long claimId, String permission) {
        return legacyClaim(claimId) && medicalAction(auth, claimId, permission);
    }

    private boolean legacyClaim(Long claimId) {
        return medicalClaims.findById(claimId).filter(c -> c.getCurrentVersion() == 0).isPresent()
                && legacyItems.existsByMedicalClaimId(claimId);
    }

    public boolean legacyReject(Authentication auth, Long claimId) {
        return legacyClaim(claimId) && medicalClaims.findById(claimId).map(c -> switch (c.getStatus()) {
            case SUBMITTED -> medicalAction(auth, claimId, RbacPermission.MEDICAL_CLAIM_BILL_SECTION_DECIDE);
            case VERIFIED_BY_HR -> medicalAction(auth, claimId, RbacPermission.MEDICAL_CLAIM_FINANCE_DECIDE);
            default -> false;
        }).orElse(false);
    }

    public boolean medicalRead(Authentication auth, Long claimId) {
        return medicalOwned(auth, claimId) || medical(auth, claimId, MEDICAL_REVIEW);
    }

    public boolean medicalAction(Authentication auth, Long claimId, String permission) {
        return medicalClaims.findById(claimId).map(c ->
                !c.getEmployee().getId().equals(SecurityUtils.currentEmployeeId(auth))
                        && permits(auth, c.getEmployee().getId(), permission)).orElse(false);
    }

    public boolean ceaAction(Authentication auth, Long claimId, String permission) {
        return ceaClaims.findById(claimId).map(c ->
                !c.getEmployee().getId().equals(SecurityUtils.currentEmployeeId(auth))
                        && permits(auth, c.getEmployee().getId(), permission)).orElse(false);
    }

    public boolean authorityHistory(Authentication auth, Long claimId) {
        if (medicalRead(auth, claimId)) return true;
        Long caller = SecurityUtils.currentEmployeeId(auth);
        if (caller == null || !medicalClaims.existsById(claimId)) return false;
        return rbac.hasOfficeScope(auth, medicalClaims.findById(claimId).orElseThrow().getEmployee().getId())
                && (managingDirector(auth) || directorFinance(auth));
    }

    public boolean directorFinanceClaim(Authentication auth, Long claimId) {
        return directorFinance(auth) && authorityScope(auth, claimId);
    }

    public boolean managingDirectorClaim(Authentication auth, Long claimId) {
        return managingDirector(auth) && authorityScope(auth, claimId);
    }

    private boolean authorityScope(Authentication auth, Long claimId) {
        return medicalClaims.findById(claimId).map(c -> rbac.hasOfficeScope(auth, c.getEmployee().getId())).orElse(false);
    }

    public boolean directorFinanceAllJci(Authentication auth) {
        return directorFinance(auth) && rbac.hasAllJciScope(auth);
    }

    public boolean managingDirectorAllJci(Authentication auth) {
        return managingDirector(auth) && rbac.hasAllJciScope(auth);
    }

    public boolean directorFinance(Authentication auth) {
        Long caller = SecurityUtils.currentEmployeeId(auth);
        if (caller == null) return false;
        try {
            authorityGate.requireCurrentDirectorFinance(caller);
            return true;
        } catch (BusinessRuleViolationException denied) {
            return false;
        }
    }

    public boolean managingDirector(Authentication auth) {
        Long caller = SecurityUtils.currentEmployeeId(auth);
        if (caller == null) return false;
        try {
            authorityGate.requireCurrentManagingDirector(caller);
            return true;
        } catch (BusinessRuleViolationException denied) {
            return false;
        }
    }

    public boolean cea(Authentication auth, Long claimId, String... permissions) {
        return ceaClaims.findById(claimId).map(c -> permits(auth, c.getEmployee().getId(), permissions)).orElse(false);
    }

    public boolean ceaRead(Authentication auth, Long claimId) {
        return cea(auth, claimId, CEA_REVIEW);
    }

    public boolean ceaReject(Authentication auth, Long claimId) {
        return ceaClaims.findById(claimId).map(c -> switch (c.getClaimStatus()) {
            case SUBMITTED -> ceaAction(auth, claimId, RbacPermission.CEA_HR_VERIFY);
            case VERIFIED -> ceaAction(auth, claimId, RbacPermission.CEA_FINANCE_SANCTION);
            default -> false;
        }).orElse(false);
    }

    private boolean permits(Authentication auth, Long employeeId, String... permissions) {
        return Arrays.stream(permissions).anyMatch(p -> rbac.hasPermissionInScope(auth, p, employeeId));
    }

    public Specification<MedicalClaim> medicalScope(Authentication auth, String... permissions) {
        return scope(auth, permissions);
    }

    public Specification<MedicalClaim> legacyScope(Authentication auth) {
        Specification<MedicalClaim> reviewers = medicalScope(auth, MEDICAL_REVIEW);
        Long caller = SecurityUtils.currentEmployeeId(auth);
        if (!self(auth, caller, RbacPermission.MEDICAL_CLAIM_SUBMIT)) return reviewers;
        return reviewers.or((root, query, cb) -> cb.equal(root.get("employee").get("id"), caller));
    }

    public Specification<EmployeeCeaClaim> ceaScope(Authentication auth, String... permissions) {
        return scope(auth, permissions);
    }

    /** Filters in SQL before pagination, document loading, and dashboard aggregation. DPC fallback matches RBAC. */
    private <T> Specification<T> scope(Authentication auth, String... permissions) {
        Specification<T> result = (root, query, cb) -> cb.disjunction();
        for (String permission : permissions) {
            ScopedAccess access = rbac.resolveScopedAccess(auth, permission);
            Specification<T> grant = (root, query, cb) -> {
                if (access instanceof ScopedAccess.AllJci) return cb.conjunction();
                if (!(access instanceof ScopedAccess.Offices offices)) return cb.disjunction();
                var employee = root.join("employee", JoinType.INNER);
                var office = employee.join("regionalOffice", JoinType.LEFT);
                var dpc = employee.join("departmentalPurchaseCentre", JoinType.LEFT);
                var dpcOffice = dpc.join("regionalOffice", JoinType.LEFT);
                return cb.coalesce(office.<Long>get("id"), dpcOffice.<Long>get("id")).in(offices.officeIds());
            };
            result = result.or(grant);
        }
        return result;
    }
}
