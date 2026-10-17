package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.*;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.*;
import in.gov.jci.hrms.exception.WorkforceSeparationStateException;
import in.gov.jci.hrms.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Release 11 – workforce separation lifecycle.
 *
 * <p>State machine: DRAFT → SUBMITTED → APPROVED → EFFECTIVE (terminal success).
 * Vacancy release and POST-09 event are owned exclusively by POST-07 (RELEASE movement).
 * This service never writes to post_master or post_incumbency directly.
 */
@Service
@Transactional(readOnly = true)
public class WorkforceSeparationService {

    private final WorkforceSeparationRequestRepository requests;
    private final WorkforceSeparationAuditRepository audits;
    private final EmployeeRepository employees;
    private final PostMasterRepository posts;
    private final PostIncumbencyRepository incumbencies;
    private final ApplicationUserRepository users;
    private final UserRoleAssignmentRepository assignments;
    private final PostMovementService movementService;

    public WorkforceSeparationService(WorkforceSeparationRequestRepository requests,
            WorkforceSeparationAuditRepository audits,
            EmployeeRepository employees, PostMasterRepository posts,
            PostIncumbencyRepository incumbencies,
            ApplicationUserRepository users,
            UserRoleAssignmentRepository assignments,
            PostMovementService movementService) {
        this.requests = requests; this.audits = audits;
        this.employees = employees; this.posts = posts;
        this.incumbencies = incumbencies; this.users = users;
        this.assignments = assignments; this.movementService = movementService;
    }

    // ---------------------------------------------------------- read

    public WorkforceSeparationRequest get(Long id) {
        return requests.findById(id)
                .orElseThrow(() -> new MasterDataNotFoundException("WorkforceSeparationRequest", id));
    }

    public List<WorkforceSeparationAuditEntry> getAudit(Long id) {
        get(id); // fail-fast 404
        return audits.findBySeparationRequestIdOrderByOccurredAtAsc(id);
    }

    // ---------------------------------------------------------- lifecycle

    @Transactional
    public WorkforceSeparationRequest create(WorkforceSeparationCreateRequest d, String actor) {
        var existing = requests.findByCorrelationKey(d.correlationKey());
        if (existing.isPresent()) return existing.get();

        Employee emp = employees.findById(d.employeeId())
                .orElseThrow(() -> new MasterDataNotFoundException("Employee", d.employeeId()));
        PostMaster post = posts.findById(d.postId())
                .orElseThrow(() -> new MasterDataNotFoundException("PostMaster", d.postId()));

        // Fail closed: exactly one active substantive incumbency for this employee on this post as of the effective date
        long count = incumbencies.findByPostIdAsOf(d.postId(), d.effectiveDate()).stream()
                .filter(i -> i.getAssignmentType() == AssignmentType.SUBSTANTIVE
                        && i.getEmployee().getId().equals(d.employeeId()))
                .count();
        if (count != 1) {
            throw new WorkforceSeparationStateException(
                    "Exactly one active substantive incumbency is required for employee " + d.employeeId()
                    + " on post " + d.postId() + " as of " + d.effectiveDate());
        }

        String reqNum = "SEP-" + UUID.randomUUID();
        WorkforceSeparationRequest req = requests.save(
                new WorkforceSeparationRequest(reqNum, emp, post, d.reason(),
                        d.effectiveDate(), d.evidenceReference(), d.correlationKey()));

        writeAudit(req, "CREATE", actor, null, null);
        return req;
    }

    @Transactional
    public WorkforceSeparationRequest submit(Long id, String actor) {
        WorkforceSeparationRequest x = get(id);
        if (x.getStatus() != WorkforceSeparationStatus.DRAFT) {
            throw new WorkforceSeparationStateException("Cannot submit: status is " + x.getStatus());
        }
        x.submit(actor);
        x.setStatus(WorkforceSeparationStatus.SUBMITTED);
        x = requests.save(x);
        writeAudit(x, "SUBMIT", actor, null, null);
        return x;
    }

    @Transactional
    public WorkforceSeparationRequest approve(Long id, String actor) {
        WorkforceSeparationRequest x = get(id);
        if (x.getStatus() != WorkforceSeparationStatus.SUBMITTED) {
            throw new WorkforceSeparationStateException("Cannot approve: status is " + x.getStatus());
        }
        if (actor.equals(x.getSubmittedBy())) {
            throw new WorkforceSeparationStateException("Self-approval is not permitted");
        }
        x.approve(actor);
        x.setStatus(WorkforceSeparationStatus.APPROVED);
        x = requests.save(x);
        writeAudit(x, "APPROVE", actor, null, null);
        return x;
    }

    /**
     * Effective execution: drives a POST-07 RELEASE movement (maker = original submitter,
     * checker = current actor) that closes the substantive incumbency and sets the post VACANT.
     * POST-09 is emitted exactly once by POST-07's processActivation.
     * Idempotent: if already EFFECTIVE, returns the current state without side effects.
     */
    @Transactional
    public WorkforceSeparationRequest effect(Long id, String actor) {
        WorkforceSeparationRequest x = get(id);
        // Idempotent replay: already effected
        if (x.getStatus() == WorkforceSeparationStatus.EFFECTIVE) return x;
        if (x.getStatus() != WorkforceSeparationStatus.APPROVED) {
            throw new WorkforceSeparationStateException("Cannot effect separation in status: " + x.getStatus());
        }
        if (x.getEffectiveDate().isAfter(LocalDate.now())) {
            throw new WorkforceSeparationStateException(
                    "Effective date " + x.getEffectiveDate() + " has not arrived yet");
        }
        // Idempotent: movement already created but status not yet flipped (partial earlier attempt)
        if (x.getMovementRequestId() != null) {
            x.setStatus(WorkforceSeparationStatus.EFFECTIVE);
            return requests.save(x);
        }

        // Before snapshot: capture current incumbency/vacancy state
        Long postMasterId = x.getPost().getId();
        PostMaster postNow = posts.findById(postMasterId)
                .orElseThrow(() -> new MasterDataNotFoundException("PostMaster", postMasterId));
        String before = snapshot(x.getEmployee().getId(), x.getPost().getId(),
                postNow.getVacancyStatus().name(), null);

        // Drive POST-07 RELEASE: maker = original submitter, checker = current actor
        // POST-07's approve() will call processActivation() which: closes incumbency,
        // sets post VACANT, emits exactly one POST-09 committed-event.
        var draft = movementService.createDraft(PostMovementType.RELEASE,
                x.getEmployee().getId(), x.getPost().getId(), null, x.getSubmittedBy());
        var submitted = movementService.submit(draft.id(),
                new MovementSubmitDto(PostMovementType.RELEASE, x.getEmployee().getId(),
                        x.getPost().getId(), null, x.getEffectiveDate(),
                        x.getEvidenceReference(), LocalDate.now(),
                        x.getReason().name(), "Release 11 separation: " + x.getReason()),
                x.getSubmittedBy());
        var approved = movementService.approve(submitted.id(),
                new MovementApprovalDto(submitted.version(),
                        "Release 11 separation effected by " + actor),
                actor);

        x.setMovementRequestId(approved.id());
        x.setStatus(WorkforceSeparationStatus.EFFECTIVE);
        x = requests.save(x);

        String after = snapshot(x.getEmployee().getId(), x.getPost().getId(),
                "VACANT", approved.requestNumber());
        writeAudit(x, "EFFECT", actor, before, after);
        return x;
    }

    @Transactional
    public WorkforceSeparationRequest withdraw(Long id, String actor) {
        WorkforceSeparationRequest x = get(id);
        if (x.getStatus() != WorkforceSeparationStatus.DRAFT
                && x.getStatus() != WorkforceSeparationStatus.SUBMITTED) {
            throw new WorkforceSeparationStateException("Cannot withdraw: status is " + x.getStatus());
        }
        x.setStatus(WorkforceSeparationStatus.WITHDRAWN);
        x = requests.save(x);
        writeAudit(x, "WITHDRAW", actor, null, null);
        return x;
    }

    @Transactional
    public WorkforceSeparationRequest reject(Long id, String actor) {
        WorkforceSeparationRequest x = get(id);
        if (x.getStatus() != WorkforceSeparationStatus.SUBMITTED) {
            throw new WorkforceSeparationStateException("Cannot reject: status is " + x.getStatus());
        }
        if (actor.equals(x.getSubmittedBy())) {
            throw new WorkforceSeparationStateException("Self-rejection is not permitted");
        }
        x.setStatus(WorkforceSeparationStatus.REJECTED);
        x = requests.save(x);
        writeAudit(x, "REJECT", actor, null, null);
        return x;
    }

    @Transactional
    public WorkforceSeparationRequest cancel(Long id, String actor) {
        WorkforceSeparationRequest x = get(id);
        if (x.getStatus() != WorkforceSeparationStatus.APPROVED) {
            throw new WorkforceSeparationStateException("Cannot cancel: status is " + x.getStatus());
        }
        x.setStatus(WorkforceSeparationStatus.CANCELLED);
        x = requests.save(x);
        writeAudit(x, "CANCEL", actor, null, null);
        return x;
    }

    // ---------------------------------------------------------- helpers

    private void writeAudit(WorkforceSeparationRequest x, String action, String actor,
            String before, String after) {
        String role = resolveRole(actor);
        audits.save(new WorkforceSeparationAuditEntry(
                x.getId(), action, actor, role, x.getReason(), x.getEffectiveDate(),
                x.getEvidenceReference(), x.getCorrelationKey(),
                x.getEmployee().getId(), x.getPost().getId(), before, after));
    }

    /** DB-resolved role: first active role assignment for this actor username, fallback 'DB_RESOLVED'. */
    private String resolveRole(String actor) {
        return users.findByUsername(actor)
                .map(u -> assignments.findByUser_IdAndRevokedAtIsNull(u.getId())
                        .stream().map(UserRoleAssignment::getRoleCode).findFirst().orElse("DB_RESOLVED"))
                .orElse("DB_RESOLVED");
    }

    private String snapshot(Long employeeId, Long postId, String postStatus, String movementRequestNumber) {
        StringBuilder sb = new StringBuilder("{\"employeeId\":").append(employeeId)
                .append(",\"postId\":").append(postId)
                .append(",\"postVacancyStatus\":\"").append(postStatus).append("\"");
        if (movementRequestNumber != null) {
            sb.append(",\"movementRequestNumber\":\"").append(movementRequestNumber).append("\"");
        }
        sb.append("}");
        return sb.toString();
    }
}
