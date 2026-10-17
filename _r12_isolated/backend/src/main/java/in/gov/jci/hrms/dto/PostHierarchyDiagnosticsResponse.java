package in.gov.jci.hrms.dto;

import java.time.Instant;
import java.util.List;

/**
 * Result of a full hierarchy diagnostics scan across all active posts.
 *
 * @param scannedAt         timestamp when the scan was executed
 * @param totalActiveScanned number of active posts scanned
 * @param issueCount        total number of findings
 * @param issues            individual findings, sorted by severity (CYCLE_DETECTED and HOO_HAS_PARENT first, then MISSING_OP_REPORTING, then remainder)
 */
public record PostHierarchyDiagnosticsResponse(
        Instant scannedAt,
        int totalActiveScanned,
        int issueCount,
        List<PostHierarchyIssue> issues
) {}
