package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.PostHierarchyPreviewResponse;
import in.gov.jci.hrms.entity.PostCreationRequest;
import in.gov.jci.hrms.entity.PostCreationRequestType;
import in.gov.jci.hrms.entity.PostMaster;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.repository.PostCreationRequestRepository;
import in.gov.jci.hrms.repository.PostIncumbencyRepository;
import in.gov.jci.hrms.repository.PostMasterRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

/**
 * Builds a read-only hierarchy impact preview for a pending Post Creation or Identity Change request.
 *
 * <p><b>Immutability contract:</b> This preview reflects the hierarchy links as proposed at
 * submission time.  It does not recalculate based on any changes to the hierarchy that may have
 * occurred since submission.  Callers should note this in the UI.
 */
@Service
@Transactional(readOnly = true)
public class PostHierarchyPreviewService {

    private final PostCreationRequestRepository requestRepository;
    private final PostMasterRepository postMasterRepository;
    private final PostIncumbencyRepository incumbencyRepository;

    public PostHierarchyPreviewService(PostCreationRequestRepository requestRepository,
                                       PostMasterRepository postMasterRepository,
                                       PostIncumbencyRepository incumbencyRepository) {
        this.requestRepository = requestRepository;
        this.postMasterRepository = postMasterRepository;
        this.incumbencyRepository = incumbencyRepository;
    }

    public PostHierarchyPreviewResponse preview(Long requestId) {
        PostCreationRequest request = requestRepository.findById(requestId)
                .orElseThrow(() -> new MasterDataNotFoundException("PostCreationRequest", requestId));

        boolean isIdentityChange = request.getRequestType() == PostCreationRequestType.IDENTITY_CHANGE;
        PostMaster subjectPost = request.getTargetPost(); // null for CREATE_POST

        // Current hierarchy (null for CREATE_POST, from the existing PostMaster for IDENTITY_CHANGE)
        Long currentOpId = null;
        String currentOpTitle = null;
        Long currentAdminId = null;
        String currentAdminTitle = null;
        Long currentAcceptId = null;
        String currentAcceptTitle = null;
        if (isIdentityChange && subjectPost != null) {
            PostMaster curOp = subjectPost.getOperationalReportingPost();
            PostMaster curAdmin = subjectPost.getAdministrativeReportingPost();
            PostMaster curAccept = subjectPost.getAcceptingAuthorityPost();
            if (curOp != null) { currentOpId = curOp.getId(); currentOpTitle = curOp.getTitle(); }
            if (curAdmin != null) { currentAdminId = curAdmin.getId(); currentAdminTitle = curAdmin.getTitle(); }
            if (curAccept != null) { currentAcceptId = curAccept.getId(); currentAcceptTitle = curAccept.getTitle(); }
        }

        // Proposed hierarchy (from request — immutable snapshot)
        PostMaster propOp = request.getProposedOperationalReportingPost();
        PostMaster propAdmin = request.getProposedAdministrativeReportingPost();
        PostMaster propAccept = request.getProposedAcceptingAuthorityPost();

        Long propOpId = propOp == null ? null : propOp.getId();
        String propOpTitle = propOp == null ? null : propOp.getTitle();
        Long propAdminId = propAdmin == null ? null : propAdmin.getId();
        String propAdminTitle = propAdmin == null ? null : propAdmin.getTitle();
        Long propAcceptId = propAccept == null ? null : propAccept.getId();
        String propAcceptTitle = propAccept == null ? null : propAccept.getTitle();

        // Incumbent of the subject post (only meaningful for IDENTITY_CHANGE)
        boolean hasActiveIncumbent = false;
        String incumbentEmployeeCode = null;
        if (isIdentityChange && subjectPost != null) {
            var incumbencies = incumbencyRepository.findActiveSubstantiveByPostIds(List.of(subjectPost.getId()));
            if (!incumbencies.isEmpty()) {
                hasActiveIncumbent = true;
                incumbentEmployeeCode = incumbencies.get(0).getEmployee().getEmployeeCode();
            }
        }

        // Direct operational-reporting children (affected descendants)
        List<PostHierarchyPreviewResponse.AffectedPost> affectedDescendants = List.of();
        int affectedDescendantCount = 0;
        if (isIdentityChange && subjectPost != null) {
            List<PostMaster> directChildren =
                    postMasterRepository.findByOperationalReportingPost_IdAndActiveTrue(subjectPost.getId());
            affectedDescendantCount = directChildren.size();
            affectedDescendants = directChildren.stream()
                    .limit(10)
                    .map(c -> new PostHierarchyPreviewResponse.AffectedPost(c.getId(), c.getPostCode(), c.getTitle()))
                    .toList();
        }

        // Routing impact warnings
        List<String> warnings = buildWarnings(isIdentityChange, subjectPost,
                hasActiveIncumbent, affectedDescendantCount,
                currentOpId, propOpId);

        return new PostHierarchyPreviewResponse(
                request.getId(),
                request.getRequestNumber(),
                request.getRequestType(),
                request.getStatus(),
                subjectPost == null ? null : subjectPost.getId(),
                subjectPost == null ? null : subjectPost.getPostCode(),
                request.getProposedTitle(),
                currentOpId, currentOpTitle,
                currentAdminId, currentAdminTitle,
                currentAcceptId, currentAcceptTitle,
                propOpId, propOpTitle,
                propAdminId, propAdminTitle,
                propAcceptId, propAcceptTitle,
                hasActiveIncumbent,
                incumbentEmployeeCode,
                affectedDescendantCount,
                affectedDescendants,
                warnings);
    }

    private List<String> buildWarnings(boolean isIdentityChange, PostMaster subjectPost,
                                        boolean hasActiveIncumbent, int descendantCount,
                                        Long currentOpId, Long proposedOpId) {
        List<String> warnings = new ArrayList<>();
        if (!isIdentityChange) {
            warnings.add("CREATE_POST: no existing hierarchy to impact. "
                    + "The new post's hierarchy takes effect at approval time.");
            return warnings;
        }
        boolean opChanged = !java.util.Objects.equals(currentOpId, proposedOpId);
        if (opChanged) {
            warnings.add("Operational reporting parent will change. "
                    + "Leave route snapshots already submitted are frozen and will NOT be recalculated. "
                    + "Only new leave applications after approval will use the updated hierarchy.");
            warnings.add("APAR officer fields are frozen at APAR initiation time. "
                    + "Initiated APAR records will NOT be affected by this hierarchy change.");
        }
        if (hasActiveIncumbent) {
            warnings.add("The subject post has an active substantive incumbent. "
                    + "Hierarchy changes take effect immediately for future leave applications and APAR cycles "
                    + "after approval — existing in-flight transactions remain on their original routing.");
        }
        if (descendantCount > 0) {
            warnings.add(descendantCount + " post(s) report operationally to this post. "
                    + "Their future leave routing chains will also be affected by the hierarchy change.");
        }
        return warnings;
    }
}
