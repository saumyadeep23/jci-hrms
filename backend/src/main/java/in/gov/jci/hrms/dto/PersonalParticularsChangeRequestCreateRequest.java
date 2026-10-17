package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.PersonalParticularType;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

/**
 * ESS submission body for POST /api/v1/ess/personal-particulars/change-requests.
 * Only the fields relevant to {@code particularType} need be set - the
 * service fills in the rest of the composite snapshot from the employee's
 * current record (Spec Section 92). attachmentS3Key/OriginalFilename come
 * from a prior POST /api/v1/documents/upload?category=PERSONAL_PARTICULARS_CHANGE_REQUEST_ATTACHMENT
 * call, same two-step upload-then-reference pattern as CpfDisputeCreateRequest.
 * Evidence is mandatory for DISABILITY_PARTICULARS (DISABILITY_EVIDENCE_POLICY)
 * and optional for EWS/EX_SERVICEMEN/RELIGION/MOTHER_LANGUAGE
 * (RELIGION_EVIDENCE_POLICY/MOTHER_LANGUAGE_EVIDENCE_POLICY - no JCI policy
 * found requiring a caste/religion certificate or language-proficiency
 * document for a Personal &amp; Bio-Data correction; defaulted optional rather
 * than fabricated) - enforced in the service (and backstopped by V127's
 * ck_ppcr_disability_requires_evidence CHECK, unchanged by V128), not by bean
 * validation here, since the rule is conditional on particularType.
 */
public record PersonalParticularsChangeRequestCreateRequest(
        @NotNull PersonalParticularType particularType,
        Boolean requestedEws,
        Boolean requestedExServiceman,
        Boolean requestedIsPwbd,
        Long requestedDisabilityTypeId,
        @DecimalMin("0.0") @DecimalMax("100.0") BigDecimal requestedDisabilityPercentage,
        /** RELIGION only (V128). */
        Long requestedReligionId,
        /** MOTHER_LANGUAGE only (V128). */
        Long requestedMotherLanguageId,
        @NotBlank String reason,
        String attachmentS3Key,
        String attachmentOriginalFilename
) {
}
