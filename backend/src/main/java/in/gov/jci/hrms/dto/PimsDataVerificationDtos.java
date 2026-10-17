package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.PimsGovernanceRoute;
import in.gov.jci.hrms.entity.PimsIssueSource;
import in.gov.jci.hrms.entity.PimsIssueStatus;
import in.gov.jci.hrms.entity.PimsVerificationDomain;
import in.gov.jci.hrms.entity.PimsVerificationState;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * PIMS P6 Data Verification contracts. Requests deliberately carry no verifier, timestamp, lock owner or approval authority:
 * those are always derived server-side from the authenticated principal.
 */
public final class PimsDataVerificationDtos {

    private PimsDataVerificationDtos() {
    }

    // ---- requests ----------------------------------------------------------------------------------------------------

    public record DraftRequest(@NotNull Long expectedVersion, boolean nilDeclared, @Size(max = 2000) String remarks) {
    }

    public record LinkEvidenceRequest(@NotNull Long documentId, @NotNull Long expectedVersion) {
    }

    public record VersionRequest(@NotNull Long expectedVersion) {
    }

    public record VerifyRequest(@NotNull Long expectedVersion, @Size(max = 2000) String remarks, @AssertTrue(message = "Explicit confirmation is required") boolean confirmed) {
    }

    public record RaiseIssueRequest(String fieldCode, @NotBlank @Size(max = 1000) String description) {
    }

    public record ResolveIssueRequest(@NotNull Long expectedVersion, @NotBlank @Size(max = 1000) String remarks) {
    }

    public record DiscrepancyRequest(@NotBlank @Size(max = 60) String fieldCode, @NotBlank @Size(max = 1000) String description) {
    }

    public record DomainConfigRequest(boolean active, boolean evidenceRequired, boolean distinctVerifierRequired, @NotNull Long expectedVersion) {
    }

    // ---- responses ---------------------------------------------------------------------------------------------------

    public record ReadinessIssue(String code, String message) {
    }

    /** ePF verification status is shown for information only - it is an independent decision from PIMS data verification. */
    public record EvidenceView(Long linkId, Long documentId, String category, String title, String documentVerificationStatus, boolean currentVersion, Instant linkedAt, Long linkedById) {
    }

    public record IssueView(Long id, Long employeeId, PimsVerificationDomain domain, PimsIssueSource source, String fieldCode, String description, PimsIssueStatus status,
                            Long raisedById, Instant raisedAt, Long resolvedById, Instant resolvedAt, String resolutionRemarks, Long version) {
    }

    public record GovernedFieldView(String fieldCode, PimsVerificationDomain domain, String label, PimsGovernanceRoute route, boolean implemented, boolean serviceSignificant, String owner) {
    }

    public record DomainView(PimsVerificationDomain domain, String label, PimsVerificationState state, Long version, boolean nilDeclared, String draftRemarks,
                             Instant startedAt, Long startedById, Instant lastActivityAt, Long lastActivityById, Instant verifiedAt, Long verifiedById, String verificationRemarks,
                             Map<String, String> values, int recordCount, int openIssueCount, boolean evidenceRequired, List<EvidenceView> evidence,
                             List<ReadinessIssue> readiness, boolean canStart, boolean canSaveDraft, boolean canVerify, List<GovernedFieldView> governedFields) {
    }

    public record EmployeeVerificationView(Long employeeId, String employeeCode, String fullName, String officeName, String employmentStatus,
                                           int pendingDomains, int inProgressDomains, int lockedDomains, List<DomainView> domains, List<IssueView> issues) {
    }

    public record WorklistRow(Long employeeId, String employeeCode, String fullName, String officeName, String employmentStatus,
                              int pendingDomains, int inProgressDomains, int lockedDomains, int openIssues, Instant lastActivityAt, long ageingDays, PimsVerificationState overallState) {
    }

    public record DomainConfigView(PimsVerificationDomain domain, String label, boolean active, boolean evidenceRequired, boolean distinctVerifierRequired, Long version) {
    }

    // ---- dashboard (all figures come from authoritative backend state, filtered server-side by personnel scope) -------------

    public record DomainProgress(PimsVerificationDomain domain, String label, long pending, long inProgress, long verifiedLocked) {
    }

    public record EmployeeStateCounts(long pending, long inProgress, long verifiedLocked) {
    }

    public record ExceptionSummary(long openTotal, long employeesAffected, long hrRaised, long employeeDiscrepancies) {
    }

    /** PIMS verification evidence coverage: how many started domain verifications carry at least one linked evidence document. */
    public record EvidenceCoverage(long verificationsStarted, long withLinkedEvidence) {
    }

    /** ePF documentary digitisation - deliberately a separate figure from PIMS data verification. */
    public record DocumentDigitisation(long employeesInScope, long employeesWithDocuments, long currentDocuments, long documentsVerified, long documentsPending, long documentsRejected) {
    }

    public record DailyPoint(java.time.LocalDate day, long started, long verified) {
    }

    public record AgeingBucket(String bucket, long inProgressDomains) {
    }

    public record VerifierStat(Long verifierId, String verifierName, long domainsVerified) {
    }

    public record DashboardView(long totalMigratedEmployees, EmployeeStateCounts employeeStates, List<DomainProgress> domainProgress, ExceptionSummary exceptions,
                                EvidenceCoverage pimsEvidenceCoverage, DocumentDigitisation documentDigitisation, List<DailyPoint> dailyProgress,
                                List<AgeingBucket> ageing, List<VerifierStat> processing) {
    }

    public record WorklistPage(List<WorklistRow> content, long totalElements, int page, int size) {
    }

    public record GovernanceMatrixView(String matrixStatus, List<GovernedFieldView> fields) {
    }
}
