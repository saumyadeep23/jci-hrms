package in.gov.jci.hrms.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.dto.EmployeeFamilyNomineeCompositeRequest;
import in.gov.jci.hrms.dto.EmployeeFamilyNomineeCompositeResponse;
import in.gov.jci.hrms.dto.FamilyNomineeChangeRequestCreateRequest;
import in.gov.jci.hrms.dto.FamilyNomineeChangeRequestResponse;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.FamilyNomineeChangeRequest;
import in.gov.jci.hrms.entity.PersonnelChangeRequestStatus;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.ConcurrencyConflictException;
import in.gov.jci.hrms.exception.DuplicatePendingChangeRequestException;
import in.gov.jci.hrms.exception.EmployeeNotFoundException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.FamilyNomineeChangeRequestRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.Year;
import java.util.List;
import java.util.Optional;

/**
 * PIMS Phase 2B-2 (Spec Section 5/6) - Family &amp; Nominee composite change
 * requests. {@link #approve} calls the existing
 * {@code EmployeeFamilyNomineeCompositeService.save()} unchanged, so the
 * PF/Gratuity 100% share-sum rule and single-instance FATHER/MOTHER/SPOUSE
 * relationship validation are never duplicated or allowed to drift from the
 * direct-HR path.
 */
@Service
@Transactional(readOnly = true)
public class FamilyNomineeChangeRequestService {

    private final FamilyNomineeChangeRequestRepository changeRequestRepository;
    private final EmployeeFamilyNomineeCompositeService compositeService;
    private final EmployeeRepository employeeRepository;
    private final ObjectMapper objectMapper;

    public FamilyNomineeChangeRequestService(FamilyNomineeChangeRequestRepository changeRequestRepository,
                                              EmployeeFamilyNomineeCompositeService compositeService,
                                              EmployeeRepository employeeRepository,
                                              ObjectMapper objectMapper) {
        this.changeRequestRepository = changeRequestRepository;
        this.compositeService = compositeService;
        this.employeeRepository = employeeRepository;
        this.objectMapper = objectMapper;
    }

    // ---------------------------------------------------------------------------------------------- Employee self-service

    /** FN01/FN02: the whole register travels as one composite payload, never arbitrary independent field mutation. */
    @Transactional
    public FamilyNomineeChangeRequestResponse raise(Long employeeId, FamilyNomineeChangeRequestCreateRequest request) {
        Employee employee = resolveEmployee(employeeId);
        if (changeRequestRepository.existsByEmployee_IdAndStatus(employeeId, PersonnelChangeRequestStatus.PENDING)) {
            throw new DuplicatePendingChangeRequestException(
                    "A pending Family & Nominee change request already exists for this employee - it must be resolved before another can be submitted.");
        }

        EmployeeFamilyNomineeCompositeResponse current = compositeService.get(employeeId);
        FamilyNomineeChangeRequest changeRequest = new FamilyNomineeChangeRequest(
                generateRequestNumber(), employee, toJson(current), toJson(request.payload()), request.reason(), employee);
        return toResponse(changeRequestRepository.save(changeRequest));
    }

    public List<FamilyNomineeChangeRequestResponse> myRequests(Long employeeId) {
        return changeRequestRepository.findByEmployee_IdOrderByRaisedAtDesc(employeeId).stream().map(this::toResponse).toList();
    }

    public FamilyNomineeChangeRequestResponse getMine(Long employeeId, Long requestId) {
        return toResponse(ownedByOrThrow(requestId, employeeId));
    }

    @Transactional
    public FamilyNomineeChangeRequestResponse withdraw(Long employeeId, Long requestId) {
        FamilyNomineeChangeRequest changeRequest = ownedByOrThrow(requestId, employeeId);
        requireStatus(changeRequest, PersonnelChangeRequestStatus.PENDING, "withdrawn");
        changeRequest.setStatus(PersonnelChangeRequestStatus.WITHDRAWN);
        return toResponse(changeRequest);
    }

    // ---------------------------------------------------------------------------------------------- HR review

    public Page<FamilyNomineeChangeRequestResponse> search(PersonnelChangeRequestStatus status, Long employeeId, Pageable pageable) {
        return changeRequestRepository.search(status, employeeId, pageable).map(this::toResponse);
    }

    public FamilyNomineeChangeRequestResponse getForAdmin(Long requestId) {
        return toResponse(findOrThrow(requestId));
    }

    /** Resolves the protected request's subject for controller-level DB-backed scope checks. */
    public Long requestEmployeeId(Long requestId) {
        return findOrThrow(requestId).getEmployee().getId();
    }

    /** FN08: applies exactly once, via the existing composite save() (its own validation, unchanged). FN09: staleness - the live register is re-fetched and compared against the snapshot taken at submission before applying. */
    @Transactional
    public FamilyNomineeChangeRequestResponse approve(Long requestId, String remarks, Long actorId, Long expectedVersion) {
        FamilyNomineeChangeRequest changeRequest = findOrThrowWithVersionCheck(requestId, expectedVersion);
        requireStatus(changeRequest, PersonnelChangeRequestStatus.PENDING, "approved");

        EmployeeFamilyNomineeCompositeResponse storedCurrent = fromJson(changeRequest.getCurrentSnapshot(), EmployeeFamilyNomineeCompositeResponse.class);
        EmployeeFamilyNomineeCompositeResponse liveCurrent = compositeService.get(changeRequest.getEmployee().getId());
        if (!storedCurrent.equals(liveCurrent)) {
            throw new ConcurrencyConflictException("The employee's Family & Nominee register has changed since request "
                    + changeRequest.getRequestNumber() + " was raised - review the latest data; the employee must resubmit if the correction is still needed.");
        }

        EmployeeFamilyNomineeCompositeRequest payload = fromJson(changeRequest.getRequestedPayload(), EmployeeFamilyNomineeCompositeRequest.class);
        compositeService.save(changeRequest.getEmployee().getId(), payload);

        changeRequest.setStatus(PersonnelChangeRequestStatus.APPROVED);
        changeRequest.setReviewRemarks(remarks);
        changeRequest.setReviewedAt(Instant.now());
        resolveActingEmployee(actorId).ifPresent(changeRequest::setReviewedBy);
        return toResponse(changeRequest);
    }

    /** FN07: rejection never mutates the register. */
    @Transactional
    public FamilyNomineeChangeRequestResponse reject(Long requestId, String remarks, Long actorId, Long expectedVersion) {
        FamilyNomineeChangeRequest changeRequest = findOrThrowWithVersionCheck(requestId, expectedVersion);
        requireStatus(changeRequest, PersonnelChangeRequestStatus.PENDING, "rejected");
        changeRequest.setStatus(PersonnelChangeRequestStatus.REJECTED);
        changeRequest.setReviewRemarks(remarks);
        changeRequest.setReviewedAt(Instant.now());
        resolveActingEmployee(actorId).ifPresent(changeRequest::setReviewedBy);
        return toResponse(changeRequest);
    }

    // ---------------------------------------------------------------------------------------------- Internals

    private FamilyNomineeChangeRequest ownedByOrThrow(Long requestId, Long employeeId) {
        return changeRequestRepository.findByIdAndEmployee_Id(requestId, employeeId)
                .orElseThrow(() -> new MasterDataNotFoundException("Family & Nominee Change Request", requestId));
    }

    private FamilyNomineeChangeRequest findOrThrow(Long requestId) {
        return changeRequestRepository.findById(requestId)
                .orElseThrow(() -> new MasterDataNotFoundException("Family & Nominee Change Request", requestId));
    }

    private FamilyNomineeChangeRequest findOrThrowWithVersionCheck(Long requestId, Long expectedVersion) {
        FamilyNomineeChangeRequest changeRequest = findOrThrow(requestId);
        if (expectedVersion != null && !expectedVersion.equals(changeRequest.getVersion())) {
            throw new ConcurrencyConflictException("This change request has been updated by another user. Please refresh.");
        }
        return changeRequest;
    }

    private void requireStatus(FamilyNomineeChangeRequest changeRequest, PersonnelChangeRequestStatus required, String action) {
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

    private FamilyNomineeChangeRequestResponse toResponse(FamilyNomineeChangeRequest changeRequest) {
        return FamilyNomineeChangeRequestResponse.from(changeRequest,
                fromJson(changeRequest.getCurrentSnapshot(), EmployeeFamilyNomineeCompositeResponse.class),
                fromJson(changeRequest.getRequestedPayload(), EmployeeFamilyNomineeCompositeRequest.class));
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize family/nominee change request payload", e);
        }
    }

    private <T> T fromJson(String json, Class<T> type) {
        try {
            return objectMapper.readValue(json, type);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to deserialize family/nominee change request payload: " + json, e);
        }
    }

    private String generateRequestNumber() {
        String prefix = "FNCR-" + Year.now().getValue() + "-";
        long seq = changeRequestRepository.countByRequestNumberStartingWith(prefix) + 1;
        return prefix + String.format("%06d", seq);
    }
}
