package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.PostCreationRequestStatus;
import in.gov.jci.hrms.entity.PostCreationRequestType;

import java.util.List;

/**
 * Immutable snapshot preview of the hierarchy impact a pending Post Creation or Identity Change
 * request would have on the hierarchy if approved.
 *
 * <p><b>Immutability notice:</b> This preview is derived from the request as submitted.
 * It reflects the proposed state frozen at submission time and is not updated if the underlying
 * hierarchy changes after the request was submitted.
 *
 * @param requestId          internal id of the PostCreationRequest
 * @param requestNumber      human-readable request reference
 * @param requestType        CREATE_POST or IDENTITY_CHANGE
 * @param requestStatus      current status of the request
 *
 * @param subjectPostId      null for CREATE_POST; target post id for IDENTITY_CHANGE
 * @param subjectPostCode    null for CREATE_POST; target post_code for IDENTITY_CHANGE
 * @param subjectPostTitle   null for CREATE_POST; proposed title (may differ from current)
 *
 * @param currentOpReportingPostId    current operational reporting parent id (null = none / new post)
 * @param currentOpReportingPostTitle current operational reporting parent title (null if none)
 * @param currentAdminReportingPostId current administrative reporting parent id
 * @param currentAdminReportingPostTitle current administrative reporting parent title
 * @param currentAcceptingPostId      current accepting authority post id
 * @param currentAcceptingPostTitle   current accepting authority post title
 *
 * @param proposedOpReportingPostId    proposed operational reporting parent id
 * @param proposedOpReportingPostTitle proposed operational reporting parent title
 * @param proposedAdminReportingPostId proposed administrative reporting parent id
 * @param proposedAdminReportingPostTitle proposed administrative reporting parent title
 * @param proposedAcceptingPostId      proposed accepting authority post id
 * @param proposedAcceptingPostTitle   proposed accepting authority post title
 *
 * @param hasActiveIncumbent   true if the subject post has an active substantive incumbent
 * @param incumbentEmployeeCode employee code of the active substantive incumbent, null if none
 *
 * @param affectedDescendantCount number of active posts that have the subject post as their operational parent (direct children only)
 * @param affectedDescendants preview of up to 10 direct children (id, postCode, title)
 *
 * @param routingImpactWarnings advisory warnings about downstream effects (e.g. leave routing, APAR)
 */
public record PostHierarchyPreviewResponse(
        Long requestId,
        String requestNumber,
        PostCreationRequestType requestType,
        PostCreationRequestStatus requestStatus,

        Long subjectPostId,
        String subjectPostCode,
        String subjectPostTitle,

        Long currentOpReportingPostId,
        String currentOpReportingPostTitle,
        Long currentAdminReportingPostId,
        String currentAdminReportingPostTitle,
        Long currentAcceptingPostId,
        String currentAcceptingPostTitle,

        Long proposedOpReportingPostId,
        String proposedOpReportingPostTitle,
        Long proposedAdminReportingPostId,
        String proposedAdminReportingPostTitle,
        Long proposedAcceptingPostId,
        String proposedAcceptingPostTitle,

        boolean hasActiveIncumbent,
        String incumbentEmployeeCode,

        int affectedDescendantCount,
        List<PostHierarchyPreviewResponse.AffectedPost> affectedDescendants,

        List<String> routingImpactWarnings
) {
    /** Slim projection of a directly-affected descendant post. */
    public record AffectedPost(Long postId, String postCode, String title) {}
}
