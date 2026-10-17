package in.gov.jci.hrms.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.dto.PersonalParticularsChangeRequestCreateRequest;
import in.gov.jci.hrms.dto.PersonalParticularsChangeRequestResponse;
import in.gov.jci.hrms.dto.PersonalParticularsSnapshot;
import in.gov.jci.hrms.dto.SocialProfileResponse;
import in.gov.jci.hrms.entity.DisabilityPercentageBand;
import in.gov.jci.hrms.entity.DisabilityTypeMaster;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.LanguageMaster;
import in.gov.jci.hrms.entity.MinorityClassification;
import in.gov.jci.hrms.entity.PersonalParticularType;
import in.gov.jci.hrms.entity.PersonalParticularsChangeRequest;
import in.gov.jci.hrms.entity.PersonalParticularsChangeRequestStatus;
import in.gov.jci.hrms.entity.ReligionMaster;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.ConcurrencyConflictException;
import in.gov.jci.hrms.exception.DuplicatePendingChangeRequestException;
import in.gov.jci.hrms.exception.EmployeeNotFoundException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.repository.DisabilityTypeMasterRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.LanguageMasterRepository;
import in.gov.jci.hrms.repository.PersonalParticularsChangeRequestRepository;
import in.gov.jci.hrms.repository.ReligionMasterRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.Year;
import java.util.List;
import java.util.Optional;

/**
 * PIMS Personal Particulars Phase 2 (V127) + Integrated Phase 2 continuation
 * (V128) - RESTRICTED_CHANGE_REQUEST/CHANGE_REQUEST governance for Sports
 * EWS, Ex-Servicemen, the composite Disability Particulars group, and
 * (V128) Religion and Mother Language. Religion/Mother Language mutate
 * {@code Employee} directly (via {@code EmployeeService.applyReligionChange}/
 * {@code applyMotherLanguageChange}), not {@code EmployeeSocialProfile} -
 * everything else about the request lifecycle (staleness, IDOR, audit, one-
 * PENDING-per-type) is identical and fully shared, extending the existing
 * engine rather than duplicating it (this phase's own explicit instruction).
 * Same self-raise -&gt; HR-adjudicate shape as
 * {@code CpfTransactionDisputeService} (see that class's own javadoc for the
 * template this mirrors), simplified to a 3-state machine (no assignment or
 * clarification round trip):
 * <pre>
 *   PENDING -> APPROVED
 *   PENDING -> REJECTED
 *   PENDING -> WITHDRAWN
 * </pre>
 *
 * <h2>Composite atomicity (Spec Section 92, DIS27)</h2>
 * Every request's stored snapshot carries the employee's FULL Sports
 * EWS/Ex-Servicemen/Disability state, not just the one field being
 * changed - approving a DISABILITY_PARTICULARS request always applies
 * status+type+percentage together via a single
 * {@code EmployeeSocialProfileService.applyDisabilityParticulars} call, so
 * there is no window where e.g. Disability Status=NO and Disability
 * Type=VISUAL_IMPAIRMENT could both be active.
 *
 * <h2>Staleness guard (Spec Section 92, DIS29)</h2>
 * {@link #approve} re-derives the employee's LIVE current snapshot and
 * compares it (structural record equality) against the snapshot stored on
 * the request at raise time. A mismatch means the authoritative record
 * changed after the request was raised (e.g. HR made a direct edit, or a
 * different request for the same particularType was approved first - though
 * the latter is additionally blocked outright by the one-PENDING-request-
 * per-type guard) - approval is refused rather than silently overwriting
 * newer data.
 *
 * <h2>No mutation on submit/reject (DIS26/DIS28)</h2>
 * {@link #raise} only ever persists a new PersonalParticularsChangeRequest
 * row; {@link #reject} only ever changes THIS row's own status/review
 * fields. Neither calls into EmployeeSocialProfileService - only
 * {@link #approve} does.
 */
@Service
@Transactional(readOnly = true)
public class PersonalParticularsChangeRequestService {

    private final PersonalParticularsChangeRequestRepository changeRequestRepository;
    private final EmployeeRepository employeeRepository;
    private final EmployeeService employeeService;
    private final EmployeeSocialProfileService socialProfileService;
    private final DisabilityTypeMasterRepository disabilityTypeMasterRepository;
    private final ReligionMasterRepository religionMasterRepository;
    private final LanguageMasterRepository languageMasterRepository;
    private final ObjectMapper objectMapper;

    public PersonalParticularsChangeRequestService(PersonalParticularsChangeRequestRepository changeRequestRepository,
                                                     EmployeeRepository employeeRepository,
                                                     EmployeeService employeeService,
                                                     EmployeeSocialProfileService socialProfileService,
                                                     DisabilityTypeMasterRepository disabilityTypeMasterRepository,
                                                     ReligionMasterRepository religionMasterRepository,
                                                     LanguageMasterRepository languageMasterRepository,
                                                     ObjectMapper objectMapper) {
        this.changeRequestRepository = changeRequestRepository;
        this.employeeRepository = employeeRepository;
        this.employeeService = employeeService;
        this.socialProfileService = socialProfileService;
        this.disabilityTypeMasterRepository = disabilityTypeMasterRepository;
        this.religionMasterRepository = religionMasterRepository;
        this.languageMasterRepository = languageMasterRepository;
        this.objectMapper = objectMapper;
    }

    // ---------------------------------------------------------------------------------------------- Employee self-service

    /**
     * Validates (DIS25): DISABILITY_PARTICULARS requires evidence at
     * submission (DISABILITY_EVIDENCE_POLICY) and, when requestedIsPwbd is
     * true, a valid requestedDisabilityTypeId; at most one PENDING request
     * per (employee, particularType) may exist (mirrors V127's own partial
     * unique index, surfaced here as a clean 409 first). Never mutates
     * Employee/EmployeeSocialProfile (DIS26).
     */
    @Transactional
    public PersonalParticularsChangeRequestResponse raise(Long employeeId, PersonalParticularsChangeRequestCreateRequest request) {
        Employee employee = resolveEmployee(employeeId);

        if (request.particularType() == PersonalParticularType.DISABILITY_PARTICULARS
                && (request.attachmentS3Key() == null || request.attachmentS3Key().isBlank())) {
            throw new BusinessRuleViolationException(
                    "Disability Particulars change requests require supporting evidence (e.g. UDID card / medical board certificate) at submission.");
        }
        if (changeRequestRepository.existsByEmployee_IdAndParticularTypeAndStatus(
                employeeId, request.particularType(), PersonalParticularsChangeRequestStatus.PENDING)) {
            throw new DuplicatePendingChangeRequestException("A pending " + request.particularType()
                    + " change request already exists for this employee - withdraw it before raising another for the same issue.");
        }

        PersonalParticularsSnapshot current = currentSnapshotFor(employeeId);
        PersonalParticularsSnapshot requested = requestedSnapshotFrom(request, current);

        PersonalParticularsChangeRequest changeRequest = new PersonalParticularsChangeRequest(
                generateRequestNumber(), employee, request.particularType(),
                toJson(current), toJson(requested), request.reason(), employee);
        changeRequest.setAttachmentS3Key(request.attachmentS3Key());
        changeRequest.setAttachmentOriginalFilename(request.attachmentOriginalFilename());
        return toResponse(changeRequestRepository.save(changeRequest));
    }

    public List<PersonalParticularsChangeRequestResponse> myRequests(Long employeeId) {
        return changeRequestRepository.findByEmployee_IdOrderByRaisedAtDesc(employeeId).stream().map(this::toResponse).toList();
    }

    public PersonalParticularsChangeRequestResponse getMine(Long employeeId, Long requestId) {
        return toResponse(ownedByOrThrow(requestId, employeeId));
    }

    /** PENDING -> WITHDRAWN only. */
    @Transactional
    public PersonalParticularsChangeRequestResponse withdraw(Long employeeId, Long requestId) {
        PersonalParticularsChangeRequest changeRequest = ownedByOrThrow(requestId, employeeId);
        requireStatus(changeRequest, PersonalParticularsChangeRequestStatus.PENDING, "withdrawn");
        changeRequest.setStatus(PersonalParticularsChangeRequestStatus.WITHDRAWN);
        return toResponse(changeRequest);
    }

    // ---------------------------------------------------------------------------------------------- HR review

    public Page<PersonalParticularsChangeRequestResponse> search(String requestNumber, Long employeeId, PersonalParticularType particularType,
                                                                    PersonalParticularsChangeRequestStatus status, Pageable pageable) {
        return changeRequestRepository.search(requestNumber, employeeId, particularType, status, pageable).map(this::toResponse);
    }

    public PersonalParticularsChangeRequestResponse getForAdmin(Long requestId) {
        return toResponse(findOrThrow(requestId));
    }

    /**
     * UNDER_REVIEW-less PENDING -> APPROVED. Re-derives the employee's LIVE
     * snapshot and compares it against what was stored at raise time before
     * touching anything (DIS29) - see this class's own javadoc.
     */
    @Transactional
    public PersonalParticularsChangeRequestResponse approve(Long requestId, String remarks, Long expectedVersion, Long actorId) {
        PersonalParticularsChangeRequest changeRequest = findOrThrowWithVersionCheck(requestId, expectedVersion);
        requireStatus(changeRequest, PersonalParticularsChangeRequestStatus.PENDING, "approved");

        PersonalParticularsSnapshot storedCurrent = fromJson(changeRequest.getCurrentSnapshot());
        PersonalParticularsSnapshot liveCurrent = currentSnapshotFor(changeRequest.getEmployee().getId());
        if (!storedCurrent.equals(liveCurrent)) {
            throw new ConcurrencyConflictException("The employee's personal particulars have changed since request "
                    + changeRequest.getRequestNumber() + " was raised - review the latest data; the employee must resubmit if the correction is still needed.");
        }

        PersonalParticularsSnapshot requested = fromJson(changeRequest.getRequestedValues());
        applyApprovedValues(changeRequest.getEmployee().getId(), changeRequest.getParticularType(), requested);

        changeRequest.setStatus(PersonalParticularsChangeRequestStatus.APPROVED);
        changeRequest.setReviewRemarks(remarks);
        changeRequest.setReviewedAt(Instant.now());
        resolveActingEmployee(actorId).ifPresent(changeRequest::setReviewedBy);
        return toResponse(changeRequest);
    }

    /** PENDING -> REJECTED. Never touches EmployeeSocialProfile (DIS28). */
    @Transactional
    public PersonalParticularsChangeRequestResponse reject(Long requestId, String remarks, Long expectedVersion, Long actorId) {
        PersonalParticularsChangeRequest changeRequest = findOrThrowWithVersionCheck(requestId, expectedVersion);
        requireStatus(changeRequest, PersonalParticularsChangeRequestStatus.PENDING, "rejected");
        changeRequest.setStatus(PersonalParticularsChangeRequestStatus.REJECTED);
        changeRequest.setReviewRemarks(remarks);
        changeRequest.setReviewedAt(Instant.now());
        resolveActingEmployee(actorId).ifPresent(changeRequest::setReviewedBy);
        return toResponse(changeRequest);
    }

    // ---------------------------------------------------------------------------------------------- Internals

    private void applyApprovedValues(Long employeeId, PersonalParticularType particularType, PersonalParticularsSnapshot requested) {
        switch (particularType) {
            case EWS -> socialProfileService.applyEws(employeeId, Boolean.TRUE.equals(requested.ews()));
            case EX_SERVICEMEN -> socialProfileService.applyExServiceman(employeeId, Boolean.TRUE.equals(requested.exServiceman()));
            case DISABILITY_PARTICULARS -> socialProfileService.applyDisabilityParticulars(
                    employeeId, Boolean.TRUE.equals(requested.isPwbd()), requested.disabilityTypeId(), requested.disabilityPercentage());
            // V128: single-field types on Employee itself, not EmployeeSocialProfile - National Minority
            // Classification is never separately applied, it recomputes from religionId on every read.
            case RELIGION -> employeeService.applyReligionChange(employeeId, requested.religionId());
            case MOTHER_LANGUAGE -> employeeService.applyMotherLanguageChange(employeeId, requested.motherLanguageId());
        }
    }

    private PersonalParticularsSnapshot currentSnapshotFor(Long employeeId) {
        SocialProfileResponse profile = socialProfileService.getByEmployeeOrDefault(employeeId);
        Employee employee = resolveEmployee(employeeId);
        ReligionMaster religion = employee.getReligion();
        LanguageMaster motherLanguage = employee.getMotherLanguage();
        return new PersonalParticularsSnapshot(
                profile.isEws(), profile.isExServiceman(), profile.isPwbd(),
                profile.disabilityTypeId(), profile.disabilityTypeCode(), profile.disabilityTypeLabel(),
                profile.disabilityPercentage(), profile.disabilityPercentageBand(),
                religion != null ? religion.getId() : null,
                religion != null ? religion.getCode() : null,
                religion != null ? religion.getLabel() : null,
                employee.deriveNationalMinorityClassification(),
                motherLanguage != null ? motherLanguage.getId() : null,
                motherLanguage != null ? motherLanguage.getLabel() : null);
    }

    /** DIS25: validates and folds the request body's particularType-specific fields onto the employee's other (unchanged) current fields - a request only ever asks to change the fields relevant to its own particularType. */
    private PersonalParticularsSnapshot requestedSnapshotFrom(PersonalParticularsChangeRequestCreateRequest request, PersonalParticularsSnapshot current) {
        return switch (request.particularType()) {
            case EWS -> {
                Boolean requestedEws = request.requestedEws();
                if (requestedEws == null) {
                    throw new BusinessRuleViolationException("requestedEws is required for an EWS change request.");
                }
                yield withEws(current, requestedEws);
            }
            case EX_SERVICEMEN -> {
                Boolean requestedExServiceman = request.requestedExServiceman();
                if (requestedExServiceman == null) {
                    throw new BusinessRuleViolationException("requestedExServiceman is required for an EX_SERVICEMEN change request.");
                }
                yield withExServiceman(current, requestedExServiceman);
            }
            case DISABILITY_PARTICULARS -> {
                Boolean requestedIsPwbd = request.requestedIsPwbd();
                if (requestedIsPwbd == null) {
                    throw new BusinessRuleViolationException("requestedIsPwbd is required for a DISABILITY_PARTICULARS change request.");
                }
                if (!requestedIsPwbd) {
                    // DIS23/24 applied to the REQUEST itself, not just direct edits - Disability=NO can never carry a requested type/percentage.
                    yield withDisability(current, false, null, null, null, null);
                }
                Long requestedTypeId = request.requestedDisabilityTypeId();
                if (requestedTypeId == null) {
                    throw new BusinessRuleViolationException("requestedDisabilityTypeId is required when requestedIsPwbd is true.");
                }
                DisabilityTypeMaster type = disabilityTypeMasterRepository.findById(requestedTypeId)
                        .orElseThrow(() -> new MasterDataNotFoundException("Disability Type", requestedTypeId));
                BigDecimal requestedPercentage = request.requestedDisabilityPercentage();
                yield withDisability(current, true, type.getId(), type.getCode(), type.getLabel(), requestedPercentage);
            }
            case RELIGION -> {
                Long requestedReligionId = request.requestedReligionId();
                if (requestedReligionId == null) {
                    throw new BusinessRuleViolationException("requestedReligionId is required for a RELIGION change request.");
                }
                ReligionMaster religion = religionMasterRepository.findById(requestedReligionId)
                        .orElseThrow(() -> new MasterDataNotFoundException("Religion", requestedReligionId));
                // National Minority Classification is never a client-supplied value (Spec Section 74/80) -
                // it is derived here purely for display, the exact same way Employee.deriveNationalMinorityClassification()
                // derives it, since religion.getMinorityClassification() IS that derivation's only input.
                yield withReligion(current, religion.getId(), religion.getCode(), religion.getLabel(), religion.getMinorityClassification());
            }
            case MOTHER_LANGUAGE -> {
                Long requestedMotherLanguageId = request.requestedMotherLanguageId();
                if (requestedMotherLanguageId == null) {
                    throw new BusinessRuleViolationException("requestedMotherLanguageId is required for a MOTHER_LANGUAGE change request.");
                }
                LanguageMaster language = languageMasterRepository.findById(requestedMotherLanguageId)
                        .orElseThrow(() -> new MasterDataNotFoundException("Mother Language", requestedMotherLanguageId));
                yield withMotherLanguage(current, language.getId(), language.getLabel());
            }
        };
    }

    private PersonalParticularsSnapshot withEws(PersonalParticularsSnapshot base, Boolean ews) {
        return new PersonalParticularsSnapshot(ews, base.exServiceman(), base.isPwbd(),
                base.disabilityTypeId(), base.disabilityTypeCode(), base.disabilityTypeLabel(),
                base.disabilityPercentage(), base.disabilityPercentageBand(),
                base.religionId(), base.religionCode(), base.religionLabel(), base.nationalMinorityClassification(),
                base.motherLanguageId(), base.motherLanguageLabel());
    }

    private PersonalParticularsSnapshot withExServiceman(PersonalParticularsSnapshot base, Boolean exServiceman) {
        return new PersonalParticularsSnapshot(base.ews(), exServiceman, base.isPwbd(),
                base.disabilityTypeId(), base.disabilityTypeCode(), base.disabilityTypeLabel(),
                base.disabilityPercentage(), base.disabilityPercentageBand(),
                base.religionId(), base.religionCode(), base.religionLabel(), base.nationalMinorityClassification(),
                base.motherLanguageId(), base.motherLanguageLabel());
    }

    private PersonalParticularsSnapshot withDisability(PersonalParticularsSnapshot base, boolean isPwbd, Long typeId, String typeCode,
                                                         String typeLabel, BigDecimal percentage) {
        return new PersonalParticularsSnapshot(base.ews(), base.exServiceman(), isPwbd,
                typeId, typeCode, typeLabel, percentage, DisabilityPercentageBand.forExact(percentage),
                base.religionId(), base.religionCode(), base.religionLabel(), base.nationalMinorityClassification(),
                base.motherLanguageId(), base.motherLanguageLabel());
    }

    private PersonalParticularsSnapshot withReligion(PersonalParticularsSnapshot base, Long religionId, String religionCode,
                                                       String religionLabel, MinorityClassification minorityClassification) {
        return new PersonalParticularsSnapshot(base.ews(), base.exServiceman(), base.isPwbd(),
                base.disabilityTypeId(), base.disabilityTypeCode(), base.disabilityTypeLabel(),
                base.disabilityPercentage(), base.disabilityPercentageBand(),
                religionId, religionCode, religionLabel, minorityClassification,
                base.motherLanguageId(), base.motherLanguageLabel());
    }

    private PersonalParticularsSnapshot withMotherLanguage(PersonalParticularsSnapshot base, Long motherLanguageId, String motherLanguageLabel) {
        return new PersonalParticularsSnapshot(base.ews(), base.exServiceman(), base.isPwbd(),
                base.disabilityTypeId(), base.disabilityTypeCode(), base.disabilityTypeLabel(),
                base.disabilityPercentage(), base.disabilityPercentageBand(),
                base.religionId(), base.religionCode(), base.religionLabel(), base.nationalMinorityClassification(),
                motherLanguageId, motherLanguageLabel);
    }

    private PersonalParticularsChangeRequest ownedByOrThrow(Long requestId, Long employeeId) {
        return changeRequestRepository.findByIdAndEmployee_Id(requestId, employeeId)
                .orElseThrow(() -> new MasterDataNotFoundException("Personal Particulars Change Request", requestId));
    }

    private PersonalParticularsChangeRequest findOrThrow(Long requestId) {
        return changeRequestRepository.findById(requestId)
                .orElseThrow(() -> new MasterDataNotFoundException("Personal Particulars Change Request", requestId));
    }

    private PersonalParticularsChangeRequest findOrThrowWithVersionCheck(Long requestId, Long expectedVersion) {
        PersonalParticularsChangeRequest changeRequest = findOrThrow(requestId);
        if (expectedVersion != null && !expectedVersion.equals(changeRequest.getVersion())) {
            throw new ConcurrencyConflictException("This change request has been updated by another user. Please refresh.");
        }
        return changeRequest;
    }

    private void requireStatus(PersonalParticularsChangeRequest changeRequest, PersonalParticularsChangeRequestStatus required, String action) {
        if (changeRequest.getStatus() != required) {
            throw new BusinessRuleViolationException("Change request " + changeRequest.getRequestNumber() + " is "
                    + changeRequest.getStatus() + " - only a " + required + " request can be " + action + ".");
        }
    }

    private Optional<Employee> resolveActingEmployee(Long employeeId) {
        return employeeId == null ? Optional.empty() : employeeRepository.findById(employeeId);
    }

    private Employee resolveEmployee(Long employeeId) {
        return employeeRepository.findById(employeeId).orElseThrow(() -> new EmployeeNotFoundException(employeeId));
    }

    private PersonalParticularsChangeRequestResponse toResponse(PersonalParticularsChangeRequest changeRequest) {
        return PersonalParticularsChangeRequestResponse.from(changeRequest,
                fromJson(changeRequest.getCurrentSnapshot()), fromJson(changeRequest.getRequestedValues()));
    }

    private String toJson(PersonalParticularsSnapshot snapshot) {
        try {
            return objectMapper.writeValueAsString(snapshot);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize personal particulars snapshot", e);
        }
    }

    private PersonalParticularsSnapshot fromJson(String json) {
        try {
            return objectMapper.readValue(json, PersonalParticularsSnapshot.class);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to deserialize personal particulars snapshot: " + json, e);
        }
    }

    /** "PPCR-{calendar year}-{seq, 6 digits}" - same count-based-prefix generator pattern as CpfTransactionDisputeService.generateDisputeNumber. */
    private String generateRequestNumber() {
        String prefix = "PPCR-" + Year.now().getValue() + "-";
        long seq = changeRequestRepository.countByRequestNumberStartingWith(prefix) + 1;
        return prefix + String.format("%06d", seq);
    }
}
