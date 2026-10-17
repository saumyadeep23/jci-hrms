package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.StationLeaveRequestDto;
import in.gov.jci.hrms.dto.StationLeaveResponse;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.EmployeeNotFoundException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.StationLeaveRequestRepository;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@Transactional(readOnly = true)
public class StationLeaveService {
    private final StationLeaveRequestRepository repository;
    private final EmployeeRepository employeeRepository;
    private final SupervisorResolutionService supervisorResolutionService;
    private final AbsenceConflictService conflictService;
    private LeaveSanctionAuthorityResolver sanctionAuthorityResolver;

    public StationLeaveService(StationLeaveRequestRepository repository, EmployeeRepository employeeRepository,
            SupervisorResolutionService supervisorResolutionService, AbsenceConflictService conflictService) {
        this.repository = repository;
        this.employeeRepository = employeeRepository;
        this.supervisorResolutionService = supervisorResolutionService;
        this.conflictService = conflictService;
    }
    @org.springframework.beans.factory.annotation.Autowired
    void setSanctionAuthorityResolver(LeaveSanctionAuthorityResolver value) { sanctionAuthorityResolver = value; }

    @Transactional
    public StationLeaveResponse create(StationLeaveRequestDto dto, Long callerEmployeeId) {
        if (!dto.returnAt().isAfter(dto.departureAt())) {
            throw new BusinessRuleViolationException("Station Leave return must be after departure");
        }
        Employee employee = employeeRepository.findById(callerEmployeeId)
                .orElseThrow(() -> new EmployeeNotFoundException(callerEmployeeId));
        return StationLeaveResponse.from(repository.saveAndFlush(new StationLeaveRequest(employee,
                dto.departureAt(), dto.returnAt(), dto.outstationAddress(), dto.contactDetails(), dto.purpose())));
    }

    @Transactional
    public StationLeaveResponse submit(Long id, Long actorEmployeeId) {
        StationLeaveRequest request = find(id);
        require(request, StationLeaveStatus.DRAFT);
        requireOwner(request, actorEmployeeId);
        conflictService.assertIndependentStationMayReserve(request.getEmployee().getId(), request.getDepartureAt(),
                request.getReturnAt(), request.getId());
        if (sanctionAuthorityResolver != null) {
            LeaveSanctionAuthorityResolver.Resolution route = sanctionAuthorityResolver.snapshot(request,
                    request.getDepartureAt().atZone(java.time.ZoneId.of("Asia/Kolkata")).toLocalDate());
            request.setReportingAuthority(route.route().get(0).employee());
            request.setCurrentAssignedTo(route.route().get(0).employee());
        } else {
            SupervisorResolutionService.SupervisorResolution authority = supervisorResolutionService
                    .resolveSupervisor(request.getEmployee().getId()).orElseThrow(() -> new BusinessRuleViolationException(
                            "AUTHORITY_CONFIGURATION_MISSING: Reporting Authority is not configured"));
            request.setReportingAuthority(authority.employee()); request.setCurrentAssignedTo(authority.employee());
        }
        request.setStatus(StationLeaveStatus.PENDING_VERIFICATION);
        return StationLeaveResponse.from(request);
    }

    @Transactional
    public StationLeaveResponse cancel(Long id, Long actorEmployeeId) {
        StationLeaveRequest request = find(id);
        requireOwner(request, actorEmployeeId);
        if (request.getStatus() != StationLeaveStatus.DRAFT && request.getStatus() != StationLeaveStatus.PENDING_VERIFICATION) {
            throw new BusinessRuleViolationException("Station Leave cannot be cancelled from status " + request.getStatus());
        }
        request.setStatus(StationLeaveStatus.CANCELLED);
        return StationLeaveResponse.from(request);
    }

    @Transactional
    public StationLeaveResponse sanction(Long id, Long actorEmployeeId, String remarks) {
        StationLeaveRequest request = find(id);
        require(request, StationLeaveStatus.PENDING_VERIFICATION);
        requireAuthority(request, actorEmployeeId);
        if (sanctionAuthorityResolver != null && !sanctionAuthorityResolver.isFinalStationAuthority(id, actorEmployeeId))
            throw new AccessDeniedException("Only the snapshotted final sanctioning authority may sanction Station Leave");
        request.setStatus(StationLeaveStatus.SANCTIONED);
        request.setDecidedByEmployee(employeeRepository.findById(actorEmployeeId)
                .orElseThrow(() -> new EmployeeNotFoundException(actorEmployeeId)));
        request.setDecisionRemarks(remarks);
        return StationLeaveResponse.from(request);
    }

    @Transactional
    public StationLeaveResponse recommend(Long id, Long actorEmployeeId, String remarks) {
        StationLeaveRequest request=find(id); require(request,StationLeaveStatus.PENDING_VERIFICATION); requireAuthority(request,actorEmployeeId);
        if(sanctionAuthorityResolver==null)throw new BusinessRuleViolationException("AUTHORITY_CONFIGURATION_MISSING");
        request.setCurrentAssignedTo(sanctionAuthorityResolver.nextStationAssignee(id,actorEmployeeId));
        return StationLeaveResponse.from(request);
    }

    @Transactional
    public StationLeaveResponse reject(Long id, Long actorEmployeeId, String remarks) {
        if (remarks == null || remarks.isBlank()) throw new BusinessRuleViolationException("Remarks are mandatory when rejecting Station Leave");
        StationLeaveRequest request = find(id);
        require(request, StationLeaveStatus.PENDING_VERIFICATION);
        requireAuthority(request, actorEmployeeId);
        request.setStatus(StationLeaveStatus.REJECTED);
        request.setDecidedByEmployee(employeeRepository.findById(actorEmployeeId)
                .orElseThrow(() -> new EmployeeNotFoundException(actorEmployeeId)));
        request.setDecisionRemarks(remarks.trim());
        return StationLeaveResponse.from(request);
    }

    @Transactional
    public StationLeaveResponse confirmReturn(Long id, Long actorEmployeeId, String remarks) {
        StationLeaveRequest request = find(id);
        require(request, StationLeaveStatus.SANCTIONED);
        // Repository evidence does not establish a separate confirming authority; permit the
        // employee to confirm their own physical return without creating attendance evidence.
        requireOwner(request, actorEmployeeId);
        request.setStatus(StationLeaveStatus.RETURN_CONFIRMED);
        request.setReturnConfirmedAt(java.time.Instant.now());
        request.setReturnConfirmedByEmployee(employeeRepository.findById(actorEmployeeId)
                .orElseThrow(() -> new EmployeeNotFoundException(actorEmployeeId)));
        request.setReturnConfirmationRemarks(remarks);
        return StationLeaveResponse.from(request);
    }

    public List<StationLeaveResponse> mine(Long employeeId) {
        return repository.findByEmployeeIdOrderByDepartureAtDesc(employeeId).stream().map(StationLeaveResponse::from).toList();
    }

    /** Route-assignee inbox for the common sanction/forwarding workbench. */
    public List<StationLeaveResponse> awaitingMyAction(Long employeeId) {
        return repository.findByCurrentAssignedToIdAndStatusOrderByDepartureAtAscCreatedAtAsc(employeeId, StationLeaveStatus.PENDING_VERIFICATION)
                .stream().map(StationLeaveResponse::from).toList();
    }

    /** Approved/outcome Station Leave projection for the existing Employee Log surface. */
    public List<StationLeaveResponse> employeeLog(Long employeeId) {
        return repository.findByEmployeeIdOrderByDepartureAtDesc(employeeId).stream()
                .filter(value -> value.getStatus() == StationLeaveStatus.SANCTIONED
                        || value.getStatus() == StationLeaveStatus.RETURN_CONFIRMED
                        || (value.getStatus() == StationLeaveStatus.CANCELLED
                            && (value.isDeemedGranted() || value.getDecidedByEmployee() != null)))
                .map(StationLeaveResponse::from).toList();
    }

    @Transactional
    public void grantDeemedPermission(LeaveApplication leave, Employee decisionActor) {
        if (!leave.isOutstationIntent() || repository.findByLinkedLeaveApplicationId(leave.getId()).isPresent()) return;
        StationLeaveRequest request = new StationLeaveRequest(leave.getEmployee(), leave.getOutstationDepartureAt(),
                leave.getOutstationReturnAt(), leave.getOutstationAddress(), leave.getOutstationContact(), leave.getReason());
        request.setLinkedLeaveApplication(leave);
        request.setStatus(StationLeaveStatus.SANCTIONED);
        request.setDeemedGranted(true);
        request.setDecidedByEmployee(decisionActor);
        request.setDecisionRemarks("Deemed granted with sanctioned leave application");
        repository.save(request);
    }

    public void applyOutstationDetails(LeaveApplication application, Boolean outstationIntent,
            java.time.Instant departureAt, java.time.Instant returnAt, String address, String contact) {
        boolean outstation = Boolean.TRUE.equals(outstationIntent);
        application.setOutstationIntent(outstation);
        if (!outstation) {
            application.setOutstationDepartureAt(null);
            application.setOutstationReturnAt(null);
            application.setOutstationAddress(null);
            application.setOutstationContact(null);
            return;
        }
        if (departureAt == null || returnAt == null || address == null || address.isBlank()
                || contact == null || contact.isBlank()) {
            throw new BusinessRuleViolationException(
                    "Outstation departure, return, address and contact details are required for Station Leave permission");
        }
        if (!returnAt.isAfter(departureAt)) {
            throw new BusinessRuleViolationException("Outstation return must be after departure");
        }
        application.setOutstationDepartureAt(departureAt);
        application.setOutstationReturnAt(returnAt);
        application.setOutstationAddress(address.trim());
        application.setOutstationContact(contact.trim());
    }

    @Transactional
    public void revokeDeemedPermission(LeaveApplication leave, String reason) {
        repository.findByLinkedLeaveApplicationId(leave.getId()).ifPresent(request -> {
            if (request.isDeemedGranted() && request.getStatus() == StationLeaveStatus.SANCTIONED) {
                request.setStatus(StationLeaveStatus.CANCELLED);
                request.setDecisionRemarks(reason);
            }
        });
    }

    private StationLeaveRequest find(Long id) {
        return repository.findById(id).orElseThrow(() -> new MasterDataNotFoundException("Station Leave", id));
    }
    private void require(StationLeaveRequest request, StationLeaveStatus expected) {
        if (request.getStatus() != expected) throw new BusinessRuleViolationException(
                "Station Leave must be " + expected + " but was " + request.getStatus());
    }
    private void requireOwner(StationLeaveRequest request, Long actorEmployeeId) {
        if (actorEmployeeId == null || !actorEmployeeId.equals(request.getEmployee().getId()))
            throw new AccessDeniedException("Only the employee who owns this Station Leave may perform this action");
    }
    private void requireAuthority(StationLeaveRequest request, Long actorEmployeeId) {
        Employee assigned=request.getCurrentAssignedTo()!=null?request.getCurrentAssignedTo():request.getReportingAuthority();
        if (actorEmployeeId == null || assigned == null || !actorEmployeeId.equals(assigned.getId()))
            throw new AccessDeniedException("Only the currently assigned route authority may decide this Station Leave");
        if (actorEmployeeId.equals(request.getEmployee().getId()))
            throw new AccessDeniedException("Self-approval is not permitted");
    }
}
