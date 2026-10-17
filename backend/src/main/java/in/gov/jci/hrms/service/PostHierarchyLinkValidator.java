package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.PostAuthorityType;
import in.gov.jci.hrms.entity.PostCreationRequestType;
import in.gov.jci.hrms.entity.PostMaster;
import in.gov.jci.hrms.exception.MasterDataValidationException;
import in.gov.jci.hrms.repository.PostAuthorityConfigurationRepository;
import in.gov.jci.hrms.repository.PostMasterRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;

/**
 * Two-phase validator for PostMaster hierarchy links proposed in a
 * Post Creation or Identity Change request.
 *
 * <p><b>Phase 1 — submit time ({@link #validate}):</b> self-reference guard.
 * Rejects any case where the post being changed (IDENTITY_CHANGE) would be
 * set as its own reporting parent.  For CREATE_POST, {@code targetPost} is
 * null so self-reference is impossible and the check is skipped.
 *
 * <p><b>Phase 2 — approval time ({@link #validateAtApproval}):</b>
 * <ul>
 *   <li>Cycle detection — walks the existing chain via the lazy associations
 *       already loaded in the approval transaction; fails if
 *       {@code subjectPostId} appears anywhere in the chain (depth ≤ {@value MAX_DEPTH}).</li>
 *   <li>HEAD_OF_ORGANISATION terminal rule — enforced only when
 *       {@code opPost} is {@code null}: a post without an operational
 *       reporting parent is the terminus of the hierarchy, which only the
 *       HoO may be.  Identification is from
 *       {@link PostAuthorityConfiguration}, never from designation text.
 *       Bootstrap exception: if no HoO has ever been configured (no
 *       {@link PostAuthorityConfiguration} row with type HEAD_OF_ORGANISATION
 *       exists at all), the first post creation with a null opPost is
 *       allowed so the HoO post itself can be seeded.</li>
 * </ul>
 */
@Service
@Transactional(readOnly = true)
public class PostHierarchyLinkValidator {

    static final int MAX_DEPTH = 50;

    private final PostMasterRepository postMasterRepository;
    private final PostAuthorityConfigurationRepository authorityConfigRepository;

    public PostHierarchyLinkValidator(PostMasterRepository postMasterRepository,
                                      PostAuthorityConfigurationRepository authorityConfigRepository) {
        this.postMasterRepository = postMasterRepository;
        this.authorityConfigRepository = authorityConfigRepository;
    }

    /**
     * Submit-time check: rejects self-references for IDENTITY_CHANGE.
     *
     * @param requestType   CREATE_POST or IDENTITY_CHANGE
     * @param targetPost    null for CREATE_POST; the post being changed for IDENTITY_CHANGE
     * @param opPost        proposed operational reporting post (may be null)
     * @param adminPost     proposed administrative reporting post (may be null)
     * @param acceptingPost proposed accepting authority post (may be null)
     */
    public void validate(PostCreationRequestType requestType,
                         PostMaster targetPost,
                         PostMaster opPost,
                         PostMaster adminPost,
                         PostMaster acceptingPost) {
        if (requestType == PostCreationRequestType.CREATE_POST || targetPost == null) {
            return; // no existing id to self-reference
        }
        Long targetId = targetPost.getId();
        if (opPost != null && opPost.getId().equals(targetId)) {
            throw new MasterDataValidationException(
                    "operational_reporting_post_id: self-reference — a post cannot be its own operational reporting post.");
        }
        if (adminPost != null && adminPost.getId().equals(targetId)) {
            throw new MasterDataValidationException(
                    "administrative_reporting_post_id: self-reference — a post cannot be its own administrative reporting post.");
        }
        if (acceptingPost != null && acceptingPost.getId().equals(targetId)) {
            throw new MasterDataValidationException(
                    "accepting_authority_post_id: self-reference — a post cannot be its own accepting authority post.");
        }
    }

    /**
     * Approval-time check: HoO terminal rule, cycle detection, and mandatory Operational Reporting.
     *
     * <p>Rule order:
     * <ol>
     *   <li>If the subject post is the current HEAD_OF_ORGANISATION it must have <em>no</em> hierarchy
     *       links at all (it is the terminus). Any non-null link throws.</li>
     *   <li>If opPost is non-null, cycle detection runs on all three chains.</li>
     *   <li>If opPost is null and the subject post is not the HoO (or is CREATE_POST without an
     *       existing HoO), {@link #enforceHoOTerminalRule} throws.</li>
     * </ol>
     *
     * @param subjectPostId null for CREATE_POST; the target post's id for IDENTITY_CHANGE
     * @param opPost        the resolved operational reporting post (may be null)
     * @param adminPost     the resolved administrative reporting post (may be null)
     * @param acceptingPost the resolved accepting authority post (may be null)
     */
    public void validateAtApproval(Long subjectPostId,
                                   PostMaster opPost,
                                   PostMaster adminPost,
                                   PostMaster acceptingPost) {
        // HoO terminal rule: the HoO is the hierarchy terminus and must carry no parent links.
        if (subjectPostId != null) {
            boolean isHoO = isHoO(subjectPostId);
            if (isHoO) {
                if (opPost != null || adminPost != null || acceptingPost != null) {
                    throw new MasterDataValidationException(
                            "The HEAD_OF_ORGANISATION post is the hierarchy terminus and must not have "
                                    + "any operational, administrative, or accepting-authority parent assigned.");
                }
                return; // HoO with all null links is valid — nothing further to check.
            }
        }

        if (opPost != null) {
            detectCycle("Operational Reporting", subjectPostId, opPost, true);
            if (adminPost != null) {
                detectCycle("Administrative Reporting", subjectPostId, adminPost, false);
            }
            if (acceptingPost != null) {
                detectCycle("Accepting Authority", subjectPostId, acceptingPost, false);
            }
        } else {
            enforceHoOTerminalRule(subjectPostId);
        }
    }

    // ---------------------------------------------------------------- private

    private boolean isHoO(Long postId) {
        return !authorityConfigRepository
                .findByPost_IdAndAuthorityTypeAndEffectiveToIsNullAndDeletedAtIsNull(
                        postId, PostAuthorityType.HEAD_OF_ORGANISATION)
                .isEmpty();
    }

    private void detectCycle(String label, Long subjectPostId, PostMaster start, boolean followOp) {
        PostMaster cursor = start;
        int depth = 0;
        while (cursor != null && depth < MAX_DEPTH) {
            if (subjectPostId != null && cursor.getId().equals(subjectPostId)) {
                throw new MasterDataValidationException(
                        label + " Post creates a reporting cycle: post id " + subjectPostId
                                + " already appears in the proposed chain.");
            }
            cursor = followOp ? cursor.getOperationalReportingPost() : null;
            depth++;
        }
    }

    /**
     * Enforced when {@code opPost == null} and the subject post is not the HoO: only the HoO
     * may lack an operational reporting parent.  A bootstrap exception allows the very first
     * CREATE_POST with null opPost when no HEAD_OF_ORGANISATION authority configuration exists yet.
     */
    private void enforceHoOTerminalRule(Long subjectPostId) {
        if (subjectPostId != null) {
            // IDENTITY_CHANGE: check if this specific post is currently the HoO
            if (!isHoO(subjectPostId)) {
                throw new MasterDataValidationException(
                        "Operational Reporting Post is mandatory for every post that is not the "
                                + "HEAD_OF_ORGANISATION. Configure the authority via Post Authority Management first.");
            }
        } else {
            // CREATE_POST with no opPost: bootstrap allowed only when no HoO is configured yet
            boolean hoOAlreadyExists = !authorityConfigRepository
                    .findEffective(PostAuthorityType.HEAD_OF_ORGANISATION,
                            null, null, null, LocalDate.now())
                    .isEmpty();
            if (hoOAlreadyExists) {
                throw new MasterDataValidationException(
                        "Operational Reporting Post is mandatory: a HEAD_OF_ORGANISATION post is "
                                + "already configured. Only one HoO terminal post is permitted.");
            }
        }
    }
}
