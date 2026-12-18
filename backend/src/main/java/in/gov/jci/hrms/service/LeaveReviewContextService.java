package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.*;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;

/** Assignee-only decision support. No mutations, no other employees' identities or leave reasons. */
@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class LeaveReviewContextService {
    private final LeaveApplicationRepository applications;
    private final EmployeeRepository employees;
    private final LeaveBalanceRepository balances;
    private final HolidayRepository holidays;
    private final ShiftResolutionService shifts;
    private final int threshold;
    public LeaveReviewContextService(LeaveApplicationRepository applications, EmployeeRepository employees,
            LeaveBalanceRepository balances, HolidayRepository holidays, ShiftResolutionService shifts,
            @Value("${hrms.leave.review.concurrent-leave-threshold:1}") int threshold) {
        this.applications = applications; this.employees = employees; this.balances = balances;
        this.holidays = holidays; this.shifts = shifts; this.threshold = Math.max(0, threshold);
    }
    public record HolidayDay(LocalDate date, String name, String kind) {}
    public record SurroundingHolidays(List<HolidayDay> prefix, List<HolidayDay> suffix, boolean prefixTruncated, boolean suffixTruncated, String explanation) {}
    public record TeamDay(LocalDate date, int scheduled, int approved, int pending, int requested,
            BigDecimal availableAfterApproval, BigDecimal availableIfAllPendingApproved, boolean thresholdExceeded) {}
    public record Team(String scope, int members, int threshold, List<TeamDay> days, String explanation) {}
    public record BalanceRow(String leaveType, int year, String authorityState, BigDecimal accrued, BigDecimal availed,
            BigDecimal held, BigDecimal available, BigDecimal appliedNow, BigDecimal heldForThisApplication,
            BigDecimal remainingPostApproval, String explanation) {}
    public record Context(Instant asOf, Team team, SurroundingHolidays holidays, List<BalanceRow> balances, String accountingMode) {}

    public Context get(Long id, LocalDate from) {
        LeaveApplication app = applications.findById(id).orElseThrow(() -> new BusinessRuleViolationException("Leave application not found"));
        List<LeaveApplication> group=CombinedLeaveGroup.managed(app)?applications.findByGroupApplicationIdOrderByIdAsc(app.getGroupApplicationId()):List.of(app);
        Set<Long> ownIds=group.stream().map(LeaveApplication::getId).collect(java.util.stream.Collectors.toSet());
        LocalDate first = from == null ? CombinedLeaveGroup.start(app) : from;
        if (first.isBefore(CombinedLeaveGroup.start(app).minusDays(366)) || first.isAfter(CombinedLeaveGroup.end(app).plusDays(366)))
            throw new BusinessRuleViolationException("Review calendar must be within one year of the requested dates");
        Employee applicant = app.getEmployee();
        LocalDate to = first.plusDays(6);
        List<Holiday> calendar = holidays.findByHolidayDateBetween(
                first.isBefore(CombinedLeaveGroup.start(app).minusDays(32)) ? first : CombinedLeaveGroup.start(app).minusDays(32),
                to.isAfter(CombinedLeaveGroup.end(app).plusDays(32)) ? to : CombinedLeaveGroup.end(app).plusDays(32));
        List<Employee> team = employees.findByDepartmentIdAndStatusIn(applicant.getDepartment().getId(),
                List.of(EmployeeStatus.ACTIVE, EmployeeStatus.ON_PROBATION, EmployeeStatus.ON_LEAVE)).stream()
                .filter(e -> sameOffice(e, applicant)).toList();
        var calendarEmployees = new ArrayList<>(team);
        if (team.stream().noneMatch(e -> e.getId().equals(applicant.getId()))) calendarEmployees.add(applicant);
        var weeklyOff = shifts.weeklyOffCalendar(calendarEmployees,
                first.isBefore(CombinedLeaveGroup.start(app).minusDays(31)) ? first : CombinedLeaveGroup.start(app).minusDays(31),
                to.isAfter(CombinedLeaveGroup.end(app).plusDays(31)) ? to : CombinedLeaveGroup.end(app).plusDays(31));
        List<LeaveApplication> overlaps = team.isEmpty() ? List.of() : applications.findTeamOverlaps(
                team.stream().map(Employee::getId).toList(), List.of(LeaveApplicationStatus.APPROVED, LeaveApplicationStatus.PENDING_APPROVAL), first, to);
        List<TeamDay> days = new ArrayList<>();
        for (LocalDate date = first; !date.isAfter(to); date = date.plusDays(1)) {
            int scheduled = 0, approvedCount = 0, pendingCount = 0, requested = 0;
            BigDecimal approvedUnits = BigDecimal.ZERO, potentialUnits = BigDecimal.ZERO;
            for (Employee employee : team) {
                if (nonWorking(employee, date, calendar, weeklyOff) != null) continue;
                scheduled++;
                int approved = 0, pending = 0;
                for (LeaveApplication leave : overlaps) {
                    if (!employee.getId().equals(leave.getEmployee().getId()) || ownIds.contains(leave.getId()) || !covers(leave, date)) continue;
                    if (leave.getStatus() == LeaveApplicationStatus.APPROVED) approved |= mask(leave);
                    else pending |= mask(leave);
                }
                if (!employee.getId().equals(applicant.getId())) {
                    if (approved != 0) approvedCount++;
                    if (pending != 0) pendingCount++;
                }
                int requestMask = employee.getId().equals(applicant.getId()) ? groupMask(group,date,LeaveApplicationStatus.PENDING_APPROVAL) : 0;
                if (requestMask != 0) requested = 1;
                // On completed applications include the application's already-approved absence once.
                if (employee.getId().equals(applicant.getId())) approved |= groupMask(group,date,LeaveApplicationStatus.APPROVED);
                approvedUnits = approvedUnits.add(units(approved | requestMask));
                potentialUnits = potentialUnits.add(units(approved | requestMask | pending));
            }
            days.add(new TeamDay(date, scheduled, approvedCount, pendingCount, requested,
                    BigDecimal.valueOf(scheduled).subtract(approvedUnits), BigDecimal.valueOf(scheduled).subtract(potentialUnits), approvedCount > threshold));
        }
        List<HolidayDay> prefix = adjacent(applicant, CombinedLeaveGroup.start(app), -1, calendar, weeklyOff);
        List<HolidayDay> suffix = adjacent(applicant, CombinedLeaveGroup.end(app), 1, calendar, weeklyOff);
        Team view = new Team("Same department and posted office", team.size(), threshold, days,
                "Counts exclude the applicant. Availability is scheduled person-days after approved absences and this request; pending requests are a separate scenario. Half-days count as 0.5. Other absence and attendance are not included. Advisory threshold only.");
        return new Context(Instant.now(), view, new SurroundingHolidays(prefix, suffix,
                prefix.size() == 31, suffix.size() == 31,
                "Adjacent gazetted holidays and roster weekly offs only; restricted holidays are not automatic days off. Calendar context does not change the sanctioned leave debit or grant permission to prefix/suffix holidays."),
                projection(app,group), app.getAccountingMode() == null ? "BALANCE" : app.getAccountingMode());
    }
    private List<BalanceRow> projection(LeaveApplication app,List<LeaveApplication> group) {
        Map<String,BigDecimal> targets=new LinkedHashMap<>();
        for(var leg:group)if(LeaveDebitCalculation.balanceBearing(leg)) {var t=LeaveDebitCalculation.target(leg);targets.merge(t.code(),t.amount(),BigDecimal::add);}
        boolean pending = app.getStatus() == LeaveApplicationStatus.PENDING_APPROVAL;
        List<BalanceRow> result = new ArrayList<>();
        for (LeaveBalance b : balances.findByEmployeeIdAndYear(app.getEmployee().getId(), app.getStartDate().getYear())) {
            boolean matches = targets.containsKey(b.getLeaveType().getCode());
            BigDecimal debit = matches && pending ? targets.get(b.getLeaveType().getCode()) : BigDecimal.ZERO;
            BigDecimal heldForApp = debit; // Submission reserves the whole debit; approval converts this hold to usage.
            BigDecimal held = b.getReservedDays().add(b.getReservedBufferDays());
            boolean unified = b.getAuthorityState() == LeaveAuthorityState.UNIFIED_ACTIVE;
            BigDecimal available = unified ? b.getUnifiedAvailableDays() : b.getAvailableDays();
            String note = unified ? "Unified statutory pool including available buffer." : "Legacy balance projection.";
            BigDecimal projected = available;
            if (b.getAuthorityState() == LeaveAuthorityState.RECONCILIATION_REQUIRED) {
                available = null; projected = null; note = "Reconciliation required; no authoritative projection.";
            } else if (debit.signum() > 0 && (held.compareTo(debit) < 0 || (unified && group.stream().filter(a->LeaveDebitCalculation.target(a).code().equals(b.getLeaveType().getCode())).map(a->zero(a.getDebitedBufferDays()).add(zero(a.getDebitedPermanentDays()))).reduce(BigDecimal.ZERO,BigDecimal::add).compareTo(debit) != 0))) {
                projected = null; heldForApp = null; note = "Reservation is missing or inconsistent; refresh/reconcile before sanction.";
            } else if (debit.signum() > 0) note += " Request already held: approval converts reservation to usage, so available is not deducted twice.";
            result.add(new BalanceRow(b.getLeaveType().getCode(), b.getYear(), b.getAuthorityState().name(), b.getCreditedDays(), b.getUsedDays(), held,
                    available, debit, heldForApp, projected, note));
        }
        for(var target:targets.entrySet())if(result.stream().noneMatch(row->row.leaveType().equals(target.getKey())))
            result.add(new BalanceRow(target.getKey(),app.getStartDate().getYear(),"MISSING",null,null,null,null,pending?target.getValue():BigDecimal.ZERO,null,null,"No balance provisioned for the debit target."));
        return result;
    }
    private static BigDecimal zero(BigDecimal value) { return value == null ? BigDecimal.ZERO : value; }
    private List<HolidayDay> adjacent(Employee e, LocalDate boundary, int direction, List<Holiday> calendar, java.util.function.BiPredicate<Employee, LocalDate> weeklyOff) {
        List<HolidayDay> result = new ArrayList<>();
        for (int i = 1; i <= 31; i++) {
            LocalDate date = boundary.plusDays((long) i * direction);
            HolidayDay day = nonWorking(e, date, calendar, weeklyOff);
            if (day == null) break;
            result.add(day);
        }
        result.sort(Comparator.comparing(HolidayDay::date)); return result;
    }
    private HolidayDay nonWorking(Employee e, LocalDate date, List<Holiday> calendar, java.util.function.BiPredicate<Employee, LocalDate> weeklyOff) {
        String state = e.getDepartmentalPurchaseCentre() != null ? e.getDepartmentalPurchaseCentre().getState()
                : e.getRegionalOffice() != null ? e.getRegionalOffice().getState() : "West Bengal";
        Optional<Holiday> holiday = calendar.stream().filter(h -> h.getHolidayDate().equals(date) && h.getHolidayType() == HolidayType.GAZETTED)
                .filter(h -> h.getState() == null || "CENTRAL".equalsIgnoreCase(h.getState()) || "ALL".equalsIgnoreCase(h.getState()) || h.getState().equalsIgnoreCase(state)).findFirst();
        if (holiday.isPresent()) return new HolidayDay(date, holiday.get().getName(), "GAZETTED");
        return weeklyOff.test(e, date) ? new HolidayDay(date, "Roster weekly off", "WEEKLY_OFF") : null;
    }
    private static boolean sameOffice(Employee a, Employee b) {
        Long ad = a.getDepartmentalPurchaseCentre() == null ? null : a.getDepartmentalPurchaseCentre().getId();
        Long bd = b.getDepartmentalPurchaseCentre() == null ? null : b.getDepartmentalPurchaseCentre().getId();
        if (ad != null || bd != null) return Objects.equals(ad, bd);
        Long ar = a.getRegionalOffice() == null ? null : a.getRegionalOffice().getId();
        Long br = b.getRegionalOffice() == null ? null : b.getRegionalOffice().getId();
        return Objects.equals(ar, br);
    }
    private static boolean covers(LeaveApplication app, LocalDate date) { return !date.isBefore(app.getStartDate()) && !date.isAfter(app.getEndDate()); }
    private static int groupMask(List<LeaveApplication> group,LocalDate date,LeaveApplicationStatus status) { int mask=0;for(var a:group)if(a.getStatus()==status&&covers(a,date))mask|=mask(a);return mask; }
    private static int mask(LeaveApplication app) { return app.getLeaveSession() == LeaveSession.FIRST_HALF ? 1 : app.getLeaveSession() == LeaveSession.SECOND_HALF ? 2 : 3; }
    private static BigDecimal units(int mask) { return BigDecimal.valueOf(Integer.bitCount(mask)).divide(BigDecimal.valueOf(2)); }
}

