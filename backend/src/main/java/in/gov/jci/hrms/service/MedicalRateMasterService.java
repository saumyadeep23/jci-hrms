package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.MedicalRateLookupResponse;
import in.gov.jci.hrms.dto.MedicalRateMasterRequest;
import in.gov.jci.hrms.dto.MedicalRateMasterResponse;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.GradeScaleMaster;
import in.gov.jci.hrms.entity.MedicalRateCategory;
import in.gov.jci.hrms.entity.MedicalRateMaster;
import in.gov.jci.hrms.entity.MedicalRateMasterStatus;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.EmployeeNotFoundException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.GradeScaleMasterRepository;
import in.gov.jci.hrms.repository.MedicalRateMasterRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.time.ZoneId;

/**
 * MED-1 maker-checker workflow for medical policy/rate master rows. A row is always created
 * PENDING_REVIEW (never directly ACTIVE, even for an administrator) and only becomes the
 * applicable ACTIVE row for its (category, itemCode, gradeScale) key once a DIFFERENT employee
 * approves it - enforced here, not just by role grants, exactly like
 * ClaimSupplementaryBillService's maker != authorizer check and CpfLoanApplicationService's
 * requireDifferentFromApplicant(). Approval supersedes (not deletes) any prior ACTIVE row for the
 * same key, so claim-time rate snapshots (MED-4) always resolve against an immutable history.
 */
@Service
@Transactional(readOnly = true)
public class MedicalRateMasterService {

    private static final String ENTITY_NAME = "Medical Rate Master";

    private final MedicalRateMasterRepository rateMasterRepository;
    private final EmployeeRepository employeeRepository;
    private final GradeScaleMasterRepository gradeScaleMasterRepository;

    public MedicalRateMasterService(MedicalRateMasterRepository rateMasterRepository,
                                     EmployeeRepository employeeRepository,
                                     GradeScaleMasterRepository gradeScaleMasterRepository) {
        this.rateMasterRepository = rateMasterRepository;
        this.employeeRepository = employeeRepository;
        this.gradeScaleMasterRepository = gradeScaleMasterRepository;
    }

    @Transactional
    public MedicalRateMasterResponse submit(MedicalRateMasterRequest request, Long submittedByEmployeeId) {
        Employee submitter = requireEmployee(submittedByEmployeeId);
        GradeScaleMaster gradeScale = request.gradeScaleId() == null ? null
                : gradeScaleMasterRepository.findById(request.gradeScaleId())
                        .orElseThrow(() -> new MasterDataNotFoundException("Grade Scale", request.gradeScaleId()));

        if (request.effectiveTo() != null && request.effectiveTo().isBefore(request.effectiveFrom())) {
            throw new BusinessRuleViolationException("effectiveTo cannot be before effectiveFrom");
        }

        MedicalRateMaster row = new MedicalRateMaster(request.category(), request.itemCode(), request.itemName(),
                gradeScale, request.unit(), request.rateAmount(), request.sourceDocument(), request.effectiveFrom(),
                submitter);
        row.setRecurrenceMonths(request.recurrenceMonths());
        row.setConditions(request.conditions());
        row.setProviderConditions(request.providerConditions());
        row.setSourcePage(request.sourcePage());
        row.setAmendmentReference(request.amendmentReference());
        row.setEffectiveTo(request.effectiveTo());

        List<MedicalRateMaster> priorVersions = rateMasterRepository
                .findByCategoryAndItemCodeOrderByVersionDesc(request.category(), request.itemCode());
        if (!priorVersions.isEmpty()) {
            row.setVersion(priorVersions.get(0).getVersion() + 1);
        }

        return MedicalRateMasterResponse.from(rateMasterRepository.saveAndFlush(row));
    }

    @Transactional
    public MedicalRateMasterResponse approve(Long id, String remarks, Long reviewerEmployeeId) {
        MedicalRateMaster row = findOrThrow(id);
        Employee reviewer = requireEmployee(reviewerEmployeeId);
        requireDifferentFromMaker(row, reviewer);
        requirePendingReview(row);

        rateMasterRepository.findActiveExactIgnoringEffectiveDate(row.getCategory(), row.getItemCode(),
                        row.getGradeScale() != null ? row.getGradeScale().getId() : null)
                .ifPresent(previouslyActive -> previouslyActive.supersede(row, Instant.now()));

        row.approve(reviewer, Instant.now(), remarks);
        return MedicalRateMasterResponse.from(row);
    }

    @Transactional
    public MedicalRateMasterResponse reject(Long id, String remarks, Long reviewerEmployeeId) {
        if (remarks == null || remarks.isBlank()) {
            throw new BusinessRuleViolationException("A reason is required to reject a medical rate master submission");
        }
        MedicalRateMaster row = findOrThrow(id);
        Employee reviewer = requireEmployee(reviewerEmployeeId);
        requireDifferentFromMaker(row, reviewer);
        requirePendingReview(row);

        row.reject(reviewer, Instant.now(), remarks);
        return MedicalRateMasterResponse.from(row);
    }

    @Transactional
    public MedicalRateMasterResponse deactivate(Long id) {
        MedicalRateMaster row = findOrThrow(id);
        if (row.getStatus() != MedicalRateMasterStatus.ACTIVE) {
            throw new BusinessRuleViolationException(ENTITY_NAME + " " + id + " is not ACTIVE");
        }
        row.markInactive();
        return MedicalRateMasterResponse.from(row);
    }

    public MedicalRateMasterResponse getById(Long id) {
        return MedicalRateMasterResponse.from(findOrThrow(id));
    }

    public Page<MedicalRateMasterResponse> listByStatus(MedicalRateMasterStatus status, Pageable pageable) {
        return rateMasterRepository.findByStatus(status, pageable).map(MedicalRateMasterResponse::from);
    }

    public Page<MedicalRateMasterResponse> listByCategory(MedicalRateCategory category, Pageable pageable) {
        return rateMasterRepository.findByCategory(category, pageable).map(MedicalRateMasterResponse::from);
    }

    public List<MedicalRateMasterResponse> history(MedicalRateCategory category, String itemCode) {
        return rateMasterRepository.findByCategoryAndItemCodeOrderByVersionDesc(category, itemCode).stream()
                .map(MedicalRateMasterResponse::from)
                .toList();
    }

    /**
     * Employee self-service lookup (MEDICAL_RATE_ELIGIBILITY_VIEW, broadly granted): ACTIVE rows
     * only, applicable to the given grade scale (grade-specific rows first, then
     * applies-to-all-grades rows), as of today - never returns PENDING_REVIEW/INACTIVE/REJECTED/
     * SUPERSEDED rows regardless of caller permissions.
     */
    public List<MedicalRateLookupResponse> lookup(MedicalRateCategory category, Long gradeScaleId, String term) {
        return rateMasterRepository.searchApplicable(category, gradeScaleId, LocalDate.now(ZoneId.of("Asia/Kolkata")), searchPattern(term)).stream()
                .map(MedicalRateLookupResponse::from)
                .toList();
    }

    /** Self-service uses the signed-in employee's grade, never a browser-supplied grade. */
    public List<MedicalRateLookupResponse> lookupForEmployee(MedicalRateCategory category, Long employeeId, String term) {
        Employee employee = requireEmployee(employeeId);
        GradeScaleMaster scale = employee.getDesignation() == null ? null : employee.getDesignation().getGradeScale();
        return lookup(category, scale == null ? null : scale.getId(), term);
    }

    private String searchPattern(String term) {
        // A non-null String in a typed LIKE expression avoids PostgreSQL lower(bytea) on null.
        return term == null || term.isBlank() ? "%" : "%" + term.trim().toLowerCase(Locale.ROOT) + "%";
    }

    private void requirePendingReview(MedicalRateMaster row) {
        if (row.getStatus() != MedicalRateMasterStatus.PENDING_REVIEW) {
            throw new BusinessRuleViolationException(
                    ENTITY_NAME + " " + row.getId() + " must be PENDING_REVIEW but is " + row.getStatus());
        }
    }

    private void requireDifferentFromMaker(MedicalRateMaster row, Employee reviewer) {
        if (row.getSubmittedBy() != null && row.getSubmittedBy().getId().equals(reviewer.getId())) {
            throw new BusinessRuleViolationException(
                    "The employee who submitted " + ENTITY_NAME + " " + row.getId() + " cannot also review it");
        }
    }

    private Employee requireEmployee(Long employeeId) {
        if (employeeId == null) {
            throw new BusinessRuleViolationException("Caller employee identity could not be resolved");
        }
        return employeeRepository.findById(employeeId)
                .orElseThrow(() -> new EmployeeNotFoundException(employeeId));
    }

    private MedicalRateMaster findOrThrow(Long id) {
        return rateMasterRepository.findById(id)
                .orElseThrow(() -> new MasterDataNotFoundException(ENTITY_NAME, id));
    }
}
