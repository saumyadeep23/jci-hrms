package in.gov.jci.hrms.dto;

/**
 * A single hierarchy diagnostic finding for one post.
 *
 * @param postId       internal id of the post carrying the issue
 * @param postCode     post_code of the affected post
 * @param title        title of the affected post
 * @param issueCode    machine-readable reason code
 * @param detail       human-readable description of the specific finding
 * @param relatedPostId  id of the linked post involved in the issue (e.g. the cycle partner, the vacant target); null when not applicable
 * @param relatedPostTitle title of the related post; null when relatedPostId is null
 */
public record PostHierarchyIssue(
        Long postId,
        String postCode,
        String title,
        PostHierarchyIssueCode issueCode,
        String detail,
        Long relatedPostId,
        String relatedPostTitle
) {}
