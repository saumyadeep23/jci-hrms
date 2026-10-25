package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.GradeScaleMaster;
import in.gov.jci.hrms.entity.MedicalAdmissibilityStatus;
import in.gov.jci.hrms.entity.MedicalClaimAdmissibilityLine;
import in.gov.jci.hrms.entity.MedicalClaimSubmissionLine;
import in.gov.jci.hrms.entity.MedicalRateMaster;
import in.gov.jci.hrms.repository.MedicalClaimAdmissibilityLineRepository;
import in.gov.jci.hrms.repository.MedicalRateMasterRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * MED-4: joins each MED-3 frozen {@link MedicalClaimSubmissionLine} against MED-1's
 * {@link MedicalRateMaster} by (category, itemCode, employee's current grade scale), producing
 * claimed/ceiling/allowed/disallowed with a reason. Called exactly once per submission, from
 * {@link MedicalClaimSubmissionService#submit}, inside that same transaction - never recomputed
 * later against a newer rate (MEDICAL_WORKFLOW_REQUIREMENTS.md's versioned-snapshot requirement).
 *
 * <p><b>Documented assumption, not yet policy-confirmed</b>: ceiling = rateAmount * quantity
 * (quantity defaults to 1 when not recorded). No rounding or recurrence-window (e.g. spectacles
 * once per N months) enforcement is performed here - both are flagged as open in
 * MEDICAL_WORKSPACE_IMPLEMENTATION_PLAN.md rather than guessed at.
 */
@Service
public class MedicalClaimAdmissibilityService {

    private final MedicalRateMasterRepository rateMasterRepository;
    private final MedicalClaimAdmissibilityLineRepository admissibilityLineRepository;

    public MedicalClaimAdmissibilityService(MedicalRateMasterRepository rateMasterRepository,
                                             MedicalClaimAdmissibilityLineRepository admissibilityLineRepository) {
        this.rateMasterRepository = rateMasterRepository;
        this.admissibilityLineRepository = admissibilityLineRepository;
    }

    @Transactional
    public List<MedicalClaimAdmissibilityLine> computeForSubmission(List<MedicalClaimSubmissionLine> lines, Employee employee) {
        Long gradeScaleId = resolveGradeScaleId(employee);
        Instant now = Instant.now();
        return lines.stream().map(line -> compute(line, gradeScaleId, now)).map(admissibilityLineRepository::save).toList();
    }

    private MedicalClaimAdmissibilityLine compute(MedicalClaimSubmissionLine line, Long gradeScaleId, Instant now) {
        BigDecimal claimed = line.getClaimedAmount();
        String itemCode = line.getItemCode();
        if (itemCode == null || itemCode.isBlank()) {
            return new MedicalClaimAdmissibilityLine(line, null, claimed, null, null, null,
                    MedicalAdmissibilityStatus.UNRESOLVED_NO_ITEM_CODE, "NO_ITEM_CODE_RECORDED_MANUAL_REVIEW_REQUIRED", now);
        }

        // Part A fix (V261): effective-dated matching must be anchored to the service date actually
        // claimed, not today's wall-clock date. A line with no recorded service date cannot be
        // verified against any rate's effective window, so it is left unresolved rather than guessed at.
        LocalDate serviceDate = line.getServiceDate();
        if (serviceDate == null) {
            return new MedicalClaimAdmissibilityLine(line, null, claimed, null, null, null,
                    MedicalAdmissibilityStatus.UNRESOLVED_NO_SERVICE_DATE, "NO_SERVICE_DATE_RECORDED_CANNOT_VERIFY_EFFECTIVE_DATE", now);
        }

        MedicalRateMaster matched = rateMasterRepository.findActiveExact(line.getCategory(), itemCode, gradeScaleId, serviceDate)
                .or(() -> gradeScaleId == null ? Optional.empty()
                        : rateMasterRepository.findActiveExact(line.getCategory(), itemCode, null, serviceDate))
                .orElse(null);

        if (matched == null) {
            return new MedicalClaimAdmissibilityLine(line, null, claimed, null, null, null,
                    MedicalAdmissibilityStatus.NO_RATE_MASTER_MATCH, "NO_ACTIVE_RATE_MASTER_FOR_ITEM_CODE", now);
        }

        BigDecimal quantity = line.getQuantity() != null ? line.getQuantity() : BigDecimal.ONE;
        BigDecimal ceiling = matched.getRateAmount().multiply(quantity);
        BigDecimal allowed = claimed.compareTo(ceiling) <= 0 ? claimed : ceiling;
        BigDecimal disallowed = claimed.subtract(allowed);
        String reason = disallowed.signum() > 0 ? "EXCEEDS_RATE_CEILING" : "WITHIN_CEILING";

        return new MedicalClaimAdmissibilityLine(line, matched, claimed, ceiling, allowed, disallowed,
                MedicalAdmissibilityStatus.MATCHED, reason, now);
    }

    private Long resolveGradeScaleId(Employee employee) {
        if (employee.getDesignation() == null) {
            return null;
        }
        GradeScaleMaster scale = employee.getDesignation().getGradeScale();
        return scale != null ? scale.getId() : null;
    }
}
