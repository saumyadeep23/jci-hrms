package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.PostHierarchyDiagnosticsResponse;
import in.gov.jci.hrms.dto.PostHierarchyIssue;
import in.gov.jci.hrms.dto.PostHierarchyIssueCode;
import in.gov.jci.hrms.entity.PostAuthorityType;
import in.gov.jci.hrms.entity.PostMaster;
import in.gov.jci.hrms.entity.VacancyStatus;
import in.gov.jci.hrms.repository.PostAuthorityConfigurationRepository;
import in.gov.jci.hrms.repository.PostMasterRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Read-only scan of all active PostMaster records for hierarchy integrity issues.
 *
 * <p>Each call re-runs the full scan against the live database — results are not cached.
 * Designed for on-demand governance review, not for high-frequency polling.
 */
@Service
@Transactional(readOnly = true)
public class PostHierarchyDiagnosticService {

    private final PostMasterRepository postMasterRepository;
    private final PostAuthorityConfigurationRepository authorityConfigRepository;

    public PostHierarchyDiagnosticService(PostMasterRepository postMasterRepository,
                                          PostAuthorityConfigurationRepository authorityConfigRepository) {
        this.postMasterRepository = postMasterRepository;
        this.authorityConfigRepository = authorityConfigRepository;
    }

    public PostHierarchyDiagnosticsResponse diagnose() {
        List<PostMaster> allPosts = postMasterRepository.findAllForDiagnostics();

        Set<Long> hooPostIds = resolveHooPostIds();

        // Build an id → PostMaster map for constant-time parent lookups
        Map<Long, PostMaster> postById = new HashMap<>(allPosts.size() * 2);
        for (PostMaster p : allPosts) {
            postById.put(p.getId(), p);
        }

        // Operational-reporting cycle detection — builds the set of post ids in any cycle
        Set<Long> cycleParticipants = detectCycleParticipants(allPosts, postById);

        List<PostHierarchyIssue> issues = new ArrayList<>();
        int activeScanned = 0;

        for (PostMaster p : allPosts) {
            if (!p.isActive()) {
                continue;
            }
            activeScanned++;

            var office = p.getRegionalOffice();
            var dpc = p.getDepartmentalPurchaseCentre();
            String postingIssue = null;
            if (office == null && dpc == null) {
                postingIssue = "No office or DPC is assigned to this post; leave routing cannot resolve its posting.";
            } else if (office != null && dpc != null) {
                postingIssue = "Both an office and a DPC are assigned; leave routing requires exactly one posting location.";
            } else if (office != null && !office.isActive()) {
                postingIssue = "The assigned office is inactive; leave routing cannot resolve its posting.";
            } else if (dpc != null && (!dpc.isActive() || dpc.getRegionalOffice() == null || !dpc.getRegionalOffice().isActive())) {
                postingIssue = "The assigned DPC or its controlling office is missing or inactive; leave routing cannot resolve its posting.";
            }
            if (postingIssue != null) {
                issues.add(issue(p, PostHierarchyIssueCode.CURRENT_POSTING_NOT_RESOLVED, postingIssue, null, null));
            }

            boolean isHoO = hooPostIds.contains(p.getId());

            PostMaster op = p.getOperationalReportingPost();
            PostMaster admin = p.getAdministrativeReportingPost();
            PostMaster accept = p.getAcceptingAuthorityPost();

            // HoO must be the terminus — no parent links allowed
            if (isHoO) {
                if (op != null) {
                    issues.add(issue(p, PostHierarchyIssueCode.HOO_HAS_PARENT,
                            "Head of Organisation post must not have an operational reporting parent.",
                            op.getId(), op.getTitle()));
                }
                if (admin != null) {
                    issues.add(issue(p, PostHierarchyIssueCode.HOO_HAS_PARENT,
                            "Head of Organisation post must not have an administrative reporting parent.",
                            admin.getId(), admin.getTitle()));
                }
                if (accept != null) {
                    issues.add(issue(p, PostHierarchyIssueCode.HOO_HAS_PARENT,
                            "Head of Organisation post must not have an accepting authority parent.",
                            accept.getId(), accept.getTitle()));
                }
                continue; // HoO needs no further checks
            }

            // Non-HoO must have an operational reporting post
            if (op == null) {
                issues.add(issue(p, PostHierarchyIssueCode.MISSING_OP_REPORTING,
                        "Active post has no operational reporting parent and is not designated as Head of Organisation.",
                        null, null));
            }

            // Self-references (data integrity guard — should not occur post-validator)
            if (op != null && op.getId().equals(p.getId())) {
                issues.add(issue(p, PostHierarchyIssueCode.SELF_REFERENCE_OP,
                        "Post names itself as its own operational reporting post.", null, null));
            }
            if (admin != null && admin.getId().equals(p.getId())) {
                issues.add(issue(p, PostHierarchyIssueCode.SELF_REFERENCE_ADMIN,
                        "Post names itself as its own administrative reporting post.", null, null));
            }
            if (accept != null && accept.getId().equals(p.getId())) {
                issues.add(issue(p, PostHierarchyIssueCode.SELF_REFERENCE_ACCEPT,
                        "Post names itself as its own accepting authority.", null, null));
            }

            // Cycle in operational reporting chain
            if (cycleParticipants.contains(p.getId())) {
                issues.add(issue(p, PostHierarchyIssueCode.CYCLE_DETECTED,
                        "Post participates in a cycle in the operational reporting chain.", null, null));
            }

            // Parent status checks — only if the parent is loaded (non-null)
            checkParentStatus(p, op, "Operational Reporting", issues, postById);
            checkParentStatus(p, admin, "Administrative Reporting", issues, postById);
            checkParentStatus(p, accept, "Accepting Authority", issues, postById);
        }

        // Sort: critical issues first
        issues.sort(SEVERITY_ORDER);

        return new PostHierarchyDiagnosticsResponse(
                Instant.now(), activeScanned, issues.size(), List.copyOf(issues));
    }

    // ---------------------------------------------------------------- private

    private Set<Long> resolveHooPostIds() {
        var configs = authorityConfigRepository.findEffective(
                PostAuthorityType.HEAD_OF_ORGANISATION, null, null, null, LocalDate.now());
        Set<Long> ids = new HashSet<>();
        for (var c : configs) {
            ids.add(c.getPost().getId()); // proxy getId() — no lazy load
        }
        return ids;
    }

    /**
     * DFS traversal to identify post ids that participate in a cycle in the operational
     * reporting chain.  Only operational reporting links are walked (cycles in admin/accept
     * chains are structurally rare and are not separately detected here).
     */
    private Set<Long> detectCycleParticipants(List<PostMaster> allPosts, Map<Long, PostMaster> postById) {
        // Build op-parent-id map using proxy getId() (no lazy initialization)
        Map<Long, Long> opParentById = new HashMap<>();
        for (PostMaster p : allPosts) {
            PostMaster op = p.getOperationalReportingPost();
            if (op != null) {
                opParentById.put(p.getId(), op.getId());
            }
        }

        Set<Long> globalVisited = new HashSet<>();
        Set<Long> cycleIds = new HashSet<>();

        for (PostMaster start : allPosts) {
            if (globalVisited.contains(start.getId())) continue;

            LinkedHashSet<Long> path = new LinkedHashSet<>();
            Long current = start.getId();

            while (current != null && !globalVisited.contains(current)) {
                if (path.contains(current)) {
                    // Everything from 'current' to end of path is in the cycle
                    boolean inCycle = false;
                    for (Long id : path) {
                        if (id.equals(current)) inCycle = true;
                        if (inCycle) cycleIds.add(id);
                    }
                    break;
                }
                path.add(current);
                current = opParentById.get(current); // null if no op parent
            }
            globalVisited.addAll(path);
        }
        return cycleIds;
    }

    private void checkParentStatus(PostMaster subject, PostMaster parent, String linkLabel,
                                    List<PostHierarchyIssue> issues, Map<Long, PostMaster> postById) {
        if (parent == null) return;
        // Resolve full entity from map (the LEFT JOIN FETCH already loaded it; fallback to map)
        PostMaster resolved = postById.getOrDefault(parent.getId(), parent);
        if (!resolved.isActive()) {
            issues.add(issue(subject, PostHierarchyIssueCode.INACTIVE_TARGET,
                    linkLabel + " parent post is inactive (active = false).",
                    resolved.getId(), resolved.getTitle()));
        } else if (resolved.getVacancyStatus() == VacancyStatus.ABOLISHED) {
            issues.add(issue(subject, PostHierarchyIssueCode.ABOLISHED_TARGET,
                    linkLabel + " parent post has been abolished.",
                    resolved.getId(), resolved.getTitle()));
        } else if (resolved.getVacancyStatus() == VacancyStatus.VACANT) {
            issues.add(issue(subject, PostHierarchyIssueCode.VACANT_TARGET,
                    linkLabel + " parent post is vacant.",
                    resolved.getId(), resolved.getTitle()));
        }
    }

    private static PostHierarchyIssue issue(PostMaster p, PostHierarchyIssueCode code, String detail,
                                             Long relatedId, String relatedTitle) {
        return new PostHierarchyIssue(p.getId(), p.getPostCode(), p.getTitle(), code, detail, relatedId, relatedTitle);
    }

    private static final int severityRank(PostHierarchyIssueCode code) {
        return switch (code) {
            case CYCLE_DETECTED -> 0;
            case HOO_HAS_PARENT -> 1;
            case SELF_REFERENCE_OP, SELF_REFERENCE_ADMIN, SELF_REFERENCE_ACCEPT -> 2;
            case MISSING_OP_REPORTING, CURRENT_POSTING_NOT_RESOLVED -> 3;
            case ABOLISHED_TARGET -> 4;
            case INACTIVE_TARGET -> 5;
            case VACANT_TARGET -> 6;
        };
    }

    private static final Comparator<PostHierarchyIssue> SEVERITY_ORDER =
            Comparator.comparingInt((PostHierarchyIssue i) -> severityRank(i.issueCode()))
                      .thenComparing(PostHierarchyIssue::postCode);
}
