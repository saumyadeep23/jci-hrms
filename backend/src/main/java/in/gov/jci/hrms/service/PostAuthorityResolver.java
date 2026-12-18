package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.AssignmentType;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeStatus;
import in.gov.jci.hrms.entity.PostAuthorityConfiguration;
import in.gov.jci.hrms.entity.PostAuthorityType;
import in.gov.jci.hrms.entity.PostIncumbency;
import in.gov.jci.hrms.entity.PostMaster;
import in.gov.jci.hrms.exception.MasterDataValidationException;
import in.gov.jci.hrms.exception.PostAuthorityResolutionException;
import in.gov.jci.hrms.repository.PostAuthorityConfigurationRepository;
import in.gov.jci.hrms.repository.PostIncumbencyRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

/**
 * POST-08: resolves which employee currently holds a post-based authority.
 *
 * <p>Authority belongs to a sanctioned post (configured in {@link PostAuthorityConfiguration},
 * effective-dated); the holder is derived only from that post's {@code post_incumbency} as of
 * the supplied business date. No employee id is ever stored in authority configuration, and
 * this resolver never consults Functional Role assignments - Liaison Officer stays on that
 * separate mechanism (see {@code LeaveAuthorityPostAssignment}).
 *
 * <p>Incumbent resolution (per post): prefer exactly one active SUBSTANTIVE incumbent; if
 * absent, allow exactly one active ACTING or ADDITIONAL_CHARGE incumbent; otherwise fail closed
 * (no eligible incumbent, duplicate SUBSTANTIVE, or ambiguous temporary charge). "Active" here
 * means the incumbency's [startDate, endDate] window covers the business date (not merely
 * today), so a historical resolution stays correct - see
 * {@link PostIncumbencyRepository#findByPostIdAsOf}.
 *
 * <p>{@link #resolve} never throws for a VACANT or AMBIGUOUS outcome - it returns a
 * {@link Resolution} with that status, so callers such as the GUI preview can show
 * Resolved/Vacant/Ambiguous without ever silently choosing an approver. {@link #resolveOrThrow}
 * is the fail-closed variant for callers (future workflow routing) that need a holder or a
 * domain error.
 */
@Service
@Transactional(readOnly = true)
public class PostAuthorityResolver {

    public enum ResolutionStatus { RESOLVED, VACANT, AMBIGUOUS }

    /**
     * Set on a VACANT {@link Resolution} exclusively when zero {@link PostAuthorityConfiguration}
     * rows exist for the scope at all - as opposed to a row existing but currently having no
     * eligible incumbent ({@link #REASON_NO_ELIGIBLE_INCUMBENT}). Callers that need to tell "HR
     * has never configured this scope" (safe to fall back to a legacy mechanism) apart from
     * "HR configured this scope but it is broken right now" (must fail closed, never fall back -
     * see {@link Resolution#isNoConfiguration()}) rely on this exact distinction.
     */
    public static final String REASON_NO_CONFIGURATION = "NO_AUTHORITY_CONFIGURED";
    /** VACANT: a configuration row exists for the scope, but no active eligible incumbent occupies it right now. */
    public static final String REASON_NO_ELIGIBLE_INCUMBENT = "NO_ELIGIBLE_INCUMBENT";

    /** Exactly the scope dimension(s) relevant to a given {@link PostAuthorityType}; the others are null. */
    public record ScopeKey(Long departmentId, Long regionalOfficeId, Long dpcId) {
        public static final ScopeKey NONE = new ScopeKey(null, null, null);
        public static ScopeKey department(Long id) { return new ScopeKey(id, null, null); }
        public static ScopeKey regionalOffice(Long id) { return new ScopeKey(null, id, null); }
        public static ScopeKey dpc(Long id) { return new ScopeKey(null, null, id); }
    }

    public record Resolution(PostAuthorityType authorityType, ScopeKey scope, LocalDate businessDate,
                              ResolutionStatus status, PostAuthorityConfiguration configuration,
                              PostMaster post, Employee holder, AssignmentType holderAssignmentType,
                              String reasonCode, String message) {
        public boolean isResolved() { return status == ResolutionStatus.RESOLVED; }

        /**
         * True only for "HR has never approved a configuration for this scope" - never true for a
         * configured-but-currently-broken scope (that is a true VACANT/AMBIGUOUS, distinguishable
         * from this by reasonCode). Callers with a legacy fallback (e.g.
         * SupervisorResolutionService's reporting-post hierarchy walk) use this to decide whether
         * falling back is safe; every other non-RESOLVED outcome must fail closed instead.
         */
        public boolean isNoConfiguration() {
            return status == ResolutionStatus.VACANT && REASON_NO_CONFIGURATION.equals(reasonCode);
        }
    }

    private final PostAuthorityConfigurationRepository configurations;
    private final PostIncumbencyRepository incumbencies;
    private ExternalOfficerChargeEligibility chargeEligibility;
    @org.springframework.beans.factory.annotation.Autowired
    public void setChargeEligibility(ExternalOfficerChargeEligibility service) { this.chargeEligibility=service; }

    public PostAuthorityResolver(PostAuthorityConfigurationRepository configurations,
                                  PostIncumbencyRepository incumbencies) {
        this.configurations = configurations;
        this.incumbencies = incumbencies;
    }

    /** Never throws for VACANT/AMBIGUOUS - see class javadoc. Throws {@link MasterDataValidationException} only for a caller-shape error (wrong scope dimension for this type). */
    public Resolution resolve(PostAuthorityType type, ScopeKey scope, LocalDate businessDate) {
        validateScope(type, scope);
        List<PostAuthorityConfiguration> configured = configurations.findEffective(
                type, scope.departmentId(), scope.regionalOfficeId(), scope.dpcId(), businessDate);

        if (type != PostAuthorityType.HOD) {
            if (configured.isEmpty()) {
                return vacant(type, scope, businessDate, null, REASON_NO_CONFIGURATION,
                        "No effective " + type + " configuration exists for this scope as of " + businessDate + ".");
            }
            if (configured.size() > 1) {
                return ambiguous(type, scope, businessDate, null, "DUPLICATE_CONFIGURATION",
                        "Multiple effective " + type + " configurations exist for this scope as of "
                                + businessDate + " (data integrity fault - expected at most one).");
            }
            return resolveIncumbentFor(type, scope, businessDate, configured.get(0));
        }

        // HOD: walk configured posts by ascending precedence; the first post with an eligible
        // incumbent wins, so authority automatically moves as senior posts fill or empty out.
        if (configured.isEmpty()) {
            return vacant(type, scope, businessDate, null, REASON_NO_CONFIGURATION,
                    "No HOD posts are configured for this department as of " + businessDate + ".");
        }
        for (PostAuthorityConfiguration candidate : configured) {
            Resolution r = resolveIncumbentFor(type, scope, businessDate, candidate);
            if (r.status() != ResolutionStatus.VACANT) {
                // RESOLVED wins outright; AMBIGUOUS fails closed rather than silently trying
                // the next-lower-precedence post, so a broken senior post is never masked.
                return r;
            }
        }
        return vacant(type, scope, businessDate, null, REASON_NO_ELIGIBLE_INCUMBENT,
                "All configured HOD posts for this department are vacant as of " + businessDate + ".");
    }

    /** Fail-closed variant: throws {@link PostAuthorityResolutionException} instead of returning VACANT/AMBIGUOUS. */
    public Resolution resolveOrThrow(PostAuthorityType type, ScopeKey scope, LocalDate businessDate) {
        Resolution r = resolve(type, scope, businessDate);
        if (!r.isResolved()) {
            throw new PostAuthorityResolutionException(r.reasonCode(), r.message());
        }
        return r;
    }

    private Resolution resolveIncumbentFor(PostAuthorityType type, ScopeKey scope, LocalDate businessDate,
                                            PostAuthorityConfiguration configuration) {
        PostMaster post = configuration.getPost();
        List<PostIncumbency> asOf = incumbencies.findByPostIdAsOf(post.getId(), businessDate).stream()
                .filter(i -> i.getEmployee().getStatus() == EmployeeStatus.ACTIVE && (chargeEligibility!=null?chargeEligibility.eligible(i.getEmployee(),businessDate):!i.getEmployee().isExternalOfficer() || i.getEmployee().hasActiveExternalCharge(businessDate)))
                .toList();

        List<PostIncumbency> substantive = asOf.stream()
                .filter(i -> i.getAssignmentType() == AssignmentType.SUBSTANTIVE)
                .toList();
        if (substantive.size() == 1) {
            return resolved(type, scope, businessDate, configuration, substantive.get(0));
        }
        if (substantive.size() > 1) {
            return ambiguous(type, scope, businessDate, configuration, "DUPLICATE_SUBSTANTIVE_INCUMBENT",
                    "Post " + post.getPostCode() + " has more than one active SUBSTANTIVE incumbent as of "
                            + businessDate + " (data integrity fault).");
        }

        List<PostIncumbency> temporary = asOf.stream()
                .filter(i -> i.getAssignmentType() == AssignmentType.ACTING
                        || i.getAssignmentType() == AssignmentType.ADDITIONAL_CHARGE)
                .toList();
        if (temporary.size() == 1) {
            return resolved(type, scope, businessDate, configuration, temporary.get(0));
        }
        if (temporary.size() > 1) {
            return ambiguous(type, scope, businessDate, configuration, "AMBIGUOUS_TEMPORARY_CHARGE",
                    "Post " + post.getPostCode() + " has more than one active ACTING/ADDITIONAL_CHARGE "
                            + "incumbent as of " + businessDate + "; no SUBSTANTIVE incumbent to prefer.");
        }

        return vacant(type, scope, businessDate, configuration, REASON_NO_ELIGIBLE_INCUMBENT,
                "Post " + post.getPostCode() + " configured for " + type + " has no eligible incumbent as of "
                        + businessDate + ".");
    }

    private Resolution resolved(PostAuthorityType type, ScopeKey scope, LocalDate businessDate,
                                 PostAuthorityConfiguration configuration, PostIncumbency incumbency) {
        return new Resolution(type, scope, businessDate, ResolutionStatus.RESOLVED, configuration,
                configuration.getPost(), incumbency.getEmployee(), incumbency.getAssignmentType(), null, null);
    }

    private Resolution vacant(PostAuthorityType type, ScopeKey scope, LocalDate businessDate,
                               PostAuthorityConfiguration configuration, String reasonCode, String message) {
        return new Resolution(type, scope, businessDate, ResolutionStatus.VACANT, configuration,
                configuration != null ? configuration.getPost() : null, null, null, reasonCode, message);
    }

    private Resolution ambiguous(PostAuthorityType type, ScopeKey scope, LocalDate businessDate,
                                  PostAuthorityConfiguration configuration, String reasonCode, String message) {
        return new Resolution(type, scope, businessDate, ResolutionStatus.AMBIGUOUS, configuration,
                configuration != null ? configuration.getPost() : null, null, null, reasonCode, message);
    }

    /** Rejects a caller-shape error (e.g. asking for HOD without a departmentId) - not a resolution outcome. */
    private void validateScope(PostAuthorityType type, ScopeKey scope) {
        boolean hasDept = scope.departmentId() != null;
        boolean hasRo = scope.regionalOfficeId() != null;
        boolean hasDpc = scope.dpcId() != null;
        switch (type) {
            case HEAD_OF_ORGANISATION -> {
                if (hasDept || hasRo || hasDpc) {
                    throw new MasterDataValidationException(type + " takes no department/regional-office/DPC scope.");
                }
            }
            case DIRECTOR, HOD -> {
                if (!hasDept || hasRo || hasDpc) {
                    throw new MasterDataValidationException(type + " requires exactly a departmentId scope.");
                }
            }
            case REGIONAL_MANAGER -> {
                if (hasDept || !hasRo || hasDpc) {
                    throw new MasterDataValidationException(type + " requires exactly a regionalOfficeId scope.");
                }
            }
            case DPC_MANAGER -> {
                if (hasDept || hasRo || !hasDpc) {
                    throw new MasterDataValidationException(type + " requires exactly a dpcId scope.");
                }
            }
        }
    }
}
