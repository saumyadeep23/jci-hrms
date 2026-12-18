package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.entity.LeaveApplicationStatus;
import in.gov.jci.hrms.entity.LeaveActionType;
import in.gov.jci.hrms.entity.LeaveWorkflowStage;
import in.gov.jci.hrms.repository.LeaveApplicationRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.HolidayRepository;
import in.gov.jci.hrms.entity.HolidayType;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.SupervisorResolutionService;
import in.gov.jci.hrms.service.ShiftResolutionService;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/leave-workbench/calendar")
public class LeaveWorkbenchCalendarController {
    private final LeaveApplicationRepository applications;
    private final SupervisorResolutionService supervisors;
    private final EmployeeRepository employees;
    private final HolidayRepository holidays;
    private final ShiftResolutionService shifts;

    public LeaveWorkbenchCalendarController(LeaveApplicationRepository applications, SupervisorResolutionService supervisors,
                                            EmployeeRepository employees, HolidayRepository holidays, ShiftResolutionService shifts) {
        this.applications = applications;
        this.supervisors = supervisors;
        this.employees = employees;
        this.holidays = holidays;
        this.shifts = shifts;
    }

    public record Entry(Long id, Long employeeId, String name, String employeeCode, String departmentCode,
                        String designation, String postingLocation, String departmentName, String scaleCode, Integer hierarchyLevel, String leaveType,
                        LocalDate startDate, LocalDate endDate, String status) {}
    public record OwnLeave(LocalDate startDate, LocalDate endDate, String category) {}
    public record HolidayDay(LocalDate date, String name) {}
    public record CalendarMonth(List<Entry> entries, List<OwnLeave> ownLeave, List<HolidayDay> holidays,
                                List<LocalDate> weeklyOffs) {}

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    @Transactional(readOnly = true)
    public CalendarMonth month(Authentication auth, @RequestParam("month") @org.springframework.format.annotation.DateTimeFormat(pattern = "uuuu-MM") YearMonth month) {
        Long officer = SecurityUtils.currentEmployeeId(auth);
        if (officer == null) throw new AccessDeniedException("No authenticated employee");
        var employee = employees.findById(officer).orElseThrow(() -> new AccessDeniedException("No authenticated employee"));
        String state = employee.getDepartmentalPurchaseCentre() != null ? employee.getDepartmentalPurchaseCentre().getState()
                : employee.getRegionalOffice() != null ? employee.getRegionalOffice().getState() : "West Bengal";
        var from = month.atDay(1);
        var to = month.atEndOfMonth();
        var statuses = List.of(LeaveApplicationStatus.PENDING_APPROVAL, LeaveApplicationStatus.APPROVED);
        var ownLeave = applications.findTeamOverlaps(List.of(officer), statuses, from, to).stream()
                .map(a -> new OwnLeave(a.getStartDate(), a.getEndDate(), a.getLeaveType().getCode())).toList();
        var holidayDays = holidays.findByHolidayDateBetween(from, to).stream()
                .filter(h -> h.getHolidayType() == HolidayType.GAZETTED)
                .filter(h -> h.getState() == null || "CENTRAL".equalsIgnoreCase(h.getState())
                        || "ALL".equalsIgnoreCase(h.getState()) || h.getState().equalsIgnoreCase(state))
                .map(h -> new HolidayDay(h.getHolidayDate(), h.getName())).distinct().toList();
        var weeklyOffs = from.datesUntil(to.plusDays(1))
                .filter(date -> shifts.resolveShiftForEmployee(officer, date).weeklyOff()).toList();
        return new CalendarMonth(teamEntries(officer, from, to, statuses), ownLeave, holidayDays, weeklyOffs);
    }

    private List<Entry> teamEntries(Long officer, LocalDate from, LocalDate to, List<LeaveApplicationStatus> statuses) {
        Map<Long, Boolean> reportsToOfficer = new HashMap<>();
        var routeActions = List.of(LeaveActionType.RECOMMEND_FORWARD, LeaveActionType.SANCTION);
        var candidates = applications.findCalendarOverlaps(officer,
                        statuses,
                        routeActions,
                        from, to);
        if (candidates.isEmpty()) return List.of();
        var candidateIds = candidates.stream().map(a -> a.getId()).toList();
        var frozenReporting = new HashSet<>(applications.findCalendarReportingApplications(officer, candidateIds));
        var actioned = new HashSet<>(applications.findCalendarActionedApplications(officer, candidateIds, routeActions));
        return candidates.stream()
                .filter(a -> !officer.equals(a.getEmployee().getId()))
                .filter(a -> (a.getStatus() == LeaveApplicationStatus.PENDING_APPROVAL
                            && a.getCurrentAssignedTo() != null && officer.equals(a.getCurrentAssignedTo().getId()))
                        || actioned.contains(a.getId()) || frozenReporting.contains(a.getId())
                        || reportsToOfficer.computeIfAbsent(a.getEmployee().getId(), id ->
                        supervisors.resolveSupervisor(id).map(supervisor -> officer.equals(supervisor.employee().getId())).orElse(false)))
                .map(a -> {
                    var employee = a.getEmployee();
                    var department = employee.getDepartment();
                    var designation = employee.getDesignation();
                    var scale = designation == null ? null : designation.getGradeScale();
                    String status = a.getStatus() == LeaveApplicationStatus.APPROVED ? "SANCTIONED"
                            : a.getWorkflowStage() == LeaveWorkflowStage.RECOMMENDED ? "FORWARDED" : "APPLIED";
                    return new Entry(a.getId(), employee.getId(), employee.getFullName(), employee.getEmployeeCode(),
                            department == null ? null : department.getCode(), designation == null ? null : designation.getTitle(),
                            employee.getDepartmentalPurchaseCentre() != null ? employee.getDepartmentalPurchaseCentre().getName()
                                    : employee.getRegionalOffice() != null ? employee.getRegionalOffice().getName() : null,
                            department == null ? null : department.getName(),
                            scale == null ? null : scale.getScaleCode(), scale == null ? null : scale.getHierarchyLevel(),
                            a.getLeaveType().getCode(), a.getStartDate(), a.getEndDate(), status);
                }).toList();
    }
}
