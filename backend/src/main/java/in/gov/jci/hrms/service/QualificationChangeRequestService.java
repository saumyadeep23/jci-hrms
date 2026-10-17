package in.gov.jci.hrms.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.dto.QualificationChangeRequestCreateRequest;
import in.gov.jci.hrms.dto.QualificationChangeRequestResponse;
import in.gov.jci.hrms.dto.QualificationRequest;
import in.gov.jci.hrms.dto.QualificationResponse;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeQualification;
import in.gov.jci.hrms.entity.PersonnelChangeRequestStatus;
import in.gov.jci.hrms.entity.QualificationChangeRequest;
import in.gov.jci.hrms.entity.QualificationChangeRequestType;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.ConcurrencyConflictException;
import in.gov.jci.hrms.exception.EmployeeNotFoundException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.repository.EmployeeQualificationRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.QualificationChangeRequestRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.Year;
import java.util.List;
import java.util.Optional;

/**
 * PIMS Phase 2B-2 (Spec Section 7) - ADD/CORRECT change requests for
 * {@link EmployeeQualification}. Approval always calls the existing
 * {@code EmployeeQualificationService.create()}/{@code update()} - the same
 * validation as a direct HR edit, never a second implementation. A
 * submission never establishes an authoritative/verified qualification by
 * itself (Q02) - {@code isVerified} stays false for a new ADD, and is reset
 * to false for a CORRECT to already-verified content (see
 * EmployeeQualification.resetVerification) - the pre-existing
 * {@code verify()} action remains the only way to set it true.
 */
@Service
@Transactional(readOnly = true)
public class QualificationChangeRequestService {

    private final QualificationChangeRequestRepository changeRequestRepository;
    private final EmployeeQualificationRepository qualificationRepository;
    private final EmployeeQualificationService qualificationService;
    private final EmployeeRepository employeeRepository;
    private final ObjectMapper objectMapper;

    public QualificationChangeRequestService(QualificationChangeRequestRepository changeRequestRepository,
                                              EmployeeQualificationRepository qualificationRepository,
                                              EmployeeQualificationService qualificationService,
                                              EmployeeRepository employeeRepository,
                                              ObjectMapper objectMapper) {
        this.changeRequestRepository = changeRequestRepository;
        this.qualificationRepository = qualificationRepository;
        this.qualificationService = qualificationService;
        this.employeeRepository = employeeRepository;
        this.objectMapper = objectMapper;
    }

    // ---------------------------------------------------------------------------------------------- Employee self-service

    @Transactional
    public QualificationChangeRequestResponse raise(Long employeeId, QualificationChangeRequestCreateRequest request) {
        Employee employee = resolveEmployee(employeeId);

        EmployeeQualification existing = null;
        String currentSnapshotJson = null;
        if (request.requestType() == QualificationChangeRequestType.CORRECT) {
            if (request.existingQualificationId() == null) {
                throw new BusinessRuleViolationException("existingQualificationId is required for a CORRECT qualification change request.");
            }
            existing = qualificationRepository.findById(request.existingQualificationId())
                    .orElseThrow(() -> new MasterDataNotFoundException("Employee Qualification", request.existingQualificationId()));
            if (!existing.getEmployee().getId().equals(employeeId)) {
                throw new MasterDataNotFoundException("Employee Qualification", request.existingQualificationId());
            }
            currentSnapshotJson = toJson(QualificationResponse.from(existing));
        } else if (request.existingQualificationId() != null) {
            throw new BusinessRuleViolationException("existingQualificationId must be omitted for an ADD qualification change request.");
        }

        QualificationChangeRequest changeRequest = new QualificationChangeRequest(
                generateRequestNumber(), employee, request.requestType(), existing, currentSnapshotJson,
                toJson(request.payload()), request.reason(), employee);
        changeRequest.setEvidenceS3Key(request.evidenceS3Key());
        changeRequest.setEvidenceOriginalFilename(request.evidenceOriginalFilename());
        return toResponse(changeRequestRepository.save(changeRequest));
    }

    public List<QualificationChangeRequestResponse> myRequests(Long employeeId) {
        return changeRequestRepository.findByEmployee_IdOrderByRaisedAtDesc(employeeId).stream().map(this::toResponse).toList();
    }

    public QualificationChangeRequestResponse getMine(Long employeeId, Long requestId) {
        return toResponse(ownedByOrThrow(requestId, employeeId));
    }

    @Transactional
    public QualificationChangeRequestResponse withdraw(Long employeeId, Long requestId) {
        QualificationChangeRequest changeRequest = ownedByOrThrow(requestId, employeeId);
        requireStatus(changeRequest, PersonnelChangeRequestStatus.PENDING, "withdrawn");
        changeRequest.setStatus(PersonnelChangeRequestStatus.WITHDRAWN);
        return toResponse(changeRequest);
    }

    // ---------------------------------------------------------------------------------------------- HR review

    public Page<QualificationChangeRequestResponse> search(PersonnelChangeRequestStatus status, Long employeeId, Pageable pageable) {
        return changeRequestRepository.search(status, employeeId, pageable).map(this::toResponse);
    }

    public QualificationChangeRequestResponse getForAdmin(Long requestId) {
        return toResponse(findOrThrow(requestId));
    }

    /** Resolves the protected request's subject for controller-level DB-backed scope checks. */
    public Long requestEmployeeId(Long requestId) {
        return findOrThrow(requestId).getEmployee().getId();
    }

    /** Q04: applies exactly once. Q06: staleness for CORRECT - re-checks the existing qualification's current state against what was snapshotted at submission before applying. */
    @Transactional
    public QualificationChangeRequestResponse approve(Long requestId, String remarks, Long actorId, Long expectedVersion) {
        QualificationChangeRequest changeRequest = findOrThrowWithVersionCheck(requestId, expectedVersion);
        requireStatus(changeRequest, PersonnelChangeRequestStatus.PENDING, "approved");

        QualificationRequest payload = fromJson(changeRequest.getRequestedPayload(), QualificationRequest.class);
        EmployeeQualification resulting;
        if (changeRequest.getRequestType() == QualificationChangeRequestType.ADD) {
            QualificationResponse created = qualificationService.create(changeRequest.getEmployee().getId(), payload);
            resulting = qualificationRepository.findById(created.id()).orElseThrow();
        } else {
            EmployeeQualification existing = changeRequest.getExistingQualification();
            QualificationResponse liveCurrent = QualificationResponse.from(existing);
            QualificationResponse storedCurrent = fromJson(changeRequest.getCurrentSnapshot(), QualificationResponse.class);
            if (!liveCurrent.equals(storedCurrent)) {
                throw new ConcurrencyConflictException("This qualification has changed since request " + changeRequest.getRequestNumber()
                        + " was raised - review the latest data; the employee must resubmit if the correction is still needed.");
            }
            boolean wasVerified = existing.isVerified();
            qualificationService.update(changeRequest.getEmployee().getId(), existing.getId(), payload);
            resulting = qualificationRepository.findById(existing.getId()).orElseThrow();
            if (wasVerified) {
                resulting.resetVerification();
            }
        }

        changeRequest.setResultingQualification(resulting);
        changeRequest.setStatus(PersonnelChangeRequestStatus.APPROVED);
        changeRequest.setReviewRemarks(remarks);
        changeRequest.setReviewedAt(Instant.now());
        resolveActingEmployee(actorId).ifPresent(changeRequest::setReviewedBy);
        return toResponse(changeRequest);
    }

    /** Q05: rejection never mutates the qualification. */
    @Transactional
    public QualificationChangeRequestResponse reject(Long requestId, String remarks, Long actorId, Long expectedVersion) {
        QualificationChangeRequest changeRequest = findOrThrowWithVersionCheck(requestId, expectedVersion);
        requireStatus(changeRequest, PersonnelChangeRequestStatus.PENDING, "rejected");
        changeRequest.setStatus(PersonnelChangeRequestStatus.REJECTED);
        changeRequest.setReviewRemarks(remarks);
        changeRequest.setReviewedAt(Instant.now());
        resolveActingEmployee(actorId).ifPresent(changeRequest::setReviewedBy);
        return toResponse(changeRequest);
    }

    // ---------------------------------------------------------------------------------------------- Internals

    private QualificationChangeRequest ownedByOrThrow(Long requestId, Long employeeId) {
        return changeRequestRepository.findByIdAndEmployee_Id(requestId, employeeId)
                .orElseThrow(() -> new MasterDataNotFoundException("Qualification Change Request", requestId));
    }

    private QualificationChangeRequest findOrThrow(Long requestId) {
        return changeRequestRepository.findById(requestId)
                .orElseThrow(() -> new MasterDataNotFoundException("Qualification Change Request", requestId));
    }

    private QualificationChangeRequest findOrThrowWithVersionCheck(Long requestId, Long expectedVersion) {
        QualificationChangeRequest changeRequest = findOrThrow(requestId);
        if (expectedVersion != null && !expectedVersion.equals(changeRequest.getVersion())) {
            throw new ConcurrencyConflictException("This change request has been updated by another user. Please refresh.");
        }
        return changeRequest;
    }

    private void requireStatus(QualificationChangeRequest changeRequest, PersonnelChangeRequestStatus required, String action) {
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

    private QualificationChangeRequestResponse toResponse(QualificationChangeRequest changeRequest) {
        QualificationResponse currentSnapshot = changeRequest.getCurrentSnapshot() != null
                ? fromJson(changeRequest.getCurrentSnapshot(), QualificationResponse.class) : null;
        QualificationRequest requestedPayload = fromJson(changeRequest.getRequestedPayload(), QualificationRequest.class);
        return QualificationChangeRequestResponse.from(changeRequest, currentSnapshot, requestedPayload);
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize qualification change request payload", e);
        }
    }

    private <T> T fromJson(String json, Class<T> type) {
        try {
            return objectMapper.readValue(json, type);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to deserialize qualification change request payload: " + json, e);
        }
    }

    private String generateRequestNumber() {
        String prefix = "QCR-" + Year.now().getValue() + "-";
        long seq = changeRequestRepository.countByRequestNumberStartingWith(prefix) + 1;
        return prefix + String.format("%06d", seq);
    }
}
