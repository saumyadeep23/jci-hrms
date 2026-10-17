package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.HolidayResponse;
import in.gov.jci.hrms.dto.LeaveApplicationResponse;
import in.gov.jci.hrms.dto.StandaloneRhApplicationRequest;
import in.gov.jci.hrms.dto.RhEligibilityResponse;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.Holiday;
import in.gov.jci.hrms.entity.HolidayType;
import in.gov.jci.hrms.entity.LeaveApplication;
import in.gov.jci.hrms.entity.LeaveApplicationStatus;
import in.gov.jci.hrms.entity.LeaveSession;
import in.gov.jci.hrms.entity.LeaveType;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.EmployeeNotFoundException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.HolidayRepository;
import in.gov.jci.hrms.repository.LeaveApplicationRepository;
import in.gov.jci.hrms.repository.LeaveBalanceRepository;
import in.gov.jci.hrms.repository.LeaveTypeRepository;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

@Service
@Transactional(readOnly = true)
public class StandaloneRhApplicationService {
    private static final Set<LeaveApplicationStatus> NON_TERMINAL = Set.of(
            LeaveApplicationStatus.DRAFT, LeaveApplicationStatus.PENDING_APPROVAL, LeaveApplicationStatus.APPROVED);
    private static final Set<LeaveApplicationStatus> ENTITLEMENT_COMMITTED = Set.of(
            LeaveApplicationStatus.PENDING_APPROVAL, LeaveApplicationStatus.APPROVED);

    private final EmployeeRepository employeeRepository;
    private final LeaveTypeRepository leaveTypeRepository;
    private final HolidayRepository holidayRepository;
    private final HolidayService holidayService;
    private final LeaveApplicationRepository applicationRepository;
    private final LeaveBalanceRepository balanceRepository;
    private final RhApplicationWindowService windowService;
    private final StationLeaveService stationLeaveService;

    public StandaloneRhApplicationService(EmployeeRepository employeeRepository, LeaveTypeRepository leaveTypeRepository,
            HolidayRepository holidayRepository, HolidayService holidayService,
            LeaveApplicationRepository applicationRepository, LeaveBalanceRepository balanceRepository,
            RhApplicationWindowService windowService, StationLeaveService stationLeaveService) {
        this.employeeRepository = employeeRepository;
        this.leaveTypeRepository = leaveTypeRepository;
        this.holidayRepository = holidayRepository;
        this.holidayService = holidayService;
        this.applicationRepository = applicationRepository;
        this.balanceRepository = balanceRepository;
        this.windowService = windowService;
        this.stationLeaveService = stationLeaveService;
    }

    @Transactional
    public LeaveApplicationResponse create(StandaloneRhApplicationRequest request, Long callerEmployeeId) {
        Employee employee = employeeRepository.findById(callerEmployeeId)
                .orElseThrow(() -> new EmployeeNotFoundException(callerEmployeeId));
        LeaveType rh = leaveTypeRepository.findByCode("RH")
                .orElseThrow(() -> new MasterDataNotFoundException("Leave Type RH", 0L));
        Holiday holiday = holidayRepository.findById(request.rhHolidayId())
                .orElseThrow(() -> new MasterDataNotFoundException("Holiday", request.rhHolidayId()));
        if (holiday.getHolidayType() != HolidayType.RESTRICTED) {
            throw new BusinessRuleViolationException("Selected holiday is not a Restricted Holiday");
        }
        List<Long> applicableIds = holidayService.getMyRestrictedHolidays(employee.getId(), holiday.getHolidayDate().getYear())
                .stream().map(HolidayResponse::id).toList();
        if (!applicableIds.contains(holiday.getId())) {
            throw new BusinessRuleViolationException("Selected RH is not applicable to your posting location");
        }
        windowService.validate(employee.getId(), holiday.getHolidayDate());
        // The annual RH balance row is the per-employee/year mutex for RH creation.
        // Lock before duplicate/annual checks so simultaneous requests cannot both pass.
        if (balanceRepository.findForUpdate(employee.getId(), rh.getId(), holiday.getHolidayDate().getYear()).isEmpty()) {
            throw new BusinessRuleViolationException("No RH eligibility/balance exists for this employee and year");
        }
        boolean duplicate = applicationRepository.findByEmployeeId(employee.getId()).stream()
                .anyMatch(a -> NON_TERMINAL.contains(a.getStatus()) && "RH".equals(a.getLeaveType().getCode())
                        && holiday.getHolidayDate().equals(a.getStartDate()));
        if (duplicate) {
            throw new BusinessRuleViolationException("An active RH application already exists for this date");
        }
        long annualUse = applicationRepository.findByEmployeeId(employee.getId()).stream()
                .filter(a -> ENTITLEMENT_COMMITTED.contains(a.getStatus()) && "RH".equals(a.getLeaveType().getCode())
                        && a.getStartDate().getYear() == holiday.getHolidayDate().getYear()).count();
        if (annualUse >= 2) {
            throw new BusinessRuleViolationException("The annual entitlement of 2 Restricted Holidays is exhausted");
        }
        LeaveApplication application = new LeaveApplication(employee, rh, holiday.getHolidayDate(), holiday.getHolidayDate(),
                BigDecimal.ONE, request.reason(), LeaveSession.FULL_DAY);
        application.setRhEntry(holiday);
        stationLeaveService.applyOutstationDetails(application, request.outstationIntent(),
                request.outstationDepartureAt(), request.outstationReturnAt(),
                request.outstationAddress(), request.outstationContact());
        return LeaveApplicationResponse.from(applicationRepository.saveAndFlush(application));
    }

    public List<RhEligibilityResponse> eligibility(Long employeeId, int year) {
        Employee employee = employeeRepository.findById(employeeId)
                .orElseThrow(() -> new EmployeeNotFoundException(employeeId));
        List<LeaveApplication> applications = applicationRepository.findByEmployeeId(employeeId);
        long annualUse = applications.stream()
                .filter(a -> ENTITLEMENT_COMMITTED.contains(a.getStatus()) && "RH".equals(a.getLeaveType().getCode())
                        && a.getStartDate().getYear() == year).count();
        boolean hasBalance = leaveTypeRepository.findByCode("RH")
                .flatMap(type -> balanceRepository.findByEmployeeIdAndLeaveTypeIdAndYear(employeeId, type.getId(), year))
                .isPresent();
        return holidayService.getMyRestrictedHolidays(employee.getId(), year).stream().map(holiday -> {
            boolean duplicate = applications.stream().anyMatch(a -> NON_TERMINAL.contains(a.getStatus())
                    && "RH".equals(a.getLeaveType().getCode()) && holiday.holidayDate().equals(a.getStartDate()));
            RhApplicationWindowService.Evaluation window = windowService.evaluate(employeeId, holiday.holidayDate());
            String reason = !hasBalance ? "No RH eligibility is provisioned for this year"
                    : annualUse >= 2 ? "The annual entitlement of 2 Restricted Holidays is exhausted"
                    : duplicate ? "An active RH application already exists for this date"
                    : !window.eligible() ? window.reason() : null;
            return new RhEligibilityResponse(holiday.id(), holiday.holidayDate(), holiday.name(), reason == null,
                    reason, window.retrospectiveDeadline());
        }).toList();
    }
}
