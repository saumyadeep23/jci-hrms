package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Shared throw-away fixture for the monthly-condonation integration tests: a unique Department with a HoD (Head Office), a synthetic Regional Office (self-created; the disposable DB has no organisational masters) with a Regional
 * Manager, HR actors and employees - plus an ANCIENT, still-unused payroll attendance period so the one-cycle-per-period rule never collides with real data or with
 * an earlier run. Functional-role assignments are removed again after each test (they are global lookups); the rest is left behind because the ledger is immutable.
 */
public abstract class LateCondonationFixture {
    private static final AtomicInteger SEQ = new AtomicInteger((int) (System.currentTimeMillis() % 400_000));

    @Autowired protected EmployeeRepository employees; @Autowired protected DepartmentRepository departments; @Autowired protected DesignationRepository designations;
    @Autowired protected RegionalOfficeRepository offices; @Autowired protected FunctionalRoleMasterRepository functionalRoles; @Autowired protected EmployeeFunctionalRoleAssignmentRepository assignments;
    @Autowired protected LeaveTypeRepository leaveTypes; @Autowired protected LeaveBalanceRepository balances; @Autowired protected DailyAttendanceRepository attendance;
    @Autowired protected LeaveLedgerEntryRepository ledger; @Autowired protected AttendanceLeaveDeductionService penaltyEngine; @Autowired protected LateCondonationCycleRepository cycleRepo;
    @Autowired protected PlatformTransactionManager txm; @Autowired protected JdbcTemplate jdbc;

    protected TransactionTemplate tx; protected int seq;
    protected Department dept; protected Designation designation; protected RegionalOffice headOffice, fieldOffice;
    protected Employee maker, admin, hod, rm, hoEmp1, hoEmp2, fieldEmp, outsider;
    protected int year, month; protected LocalDate periodStart, periodEnd;
    protected final List<java.util.UUID> assignmentIds = new ArrayList<>();
    protected LeaveType cl;

    protected void buildFixture() {
        tx = new TransactionTemplate(txm); seq = SEQ.incrementAndGet();
        // The disposable database (baseline B117) holds NO organisational masters: the fixture owns its two SYNTHETIC offices (two-digit codes 98 / 99 are reserved for it; get-or-create,
        cl = leaveTypes.findByCode("CL").orElseThrow();
        headOffice = syntheticOffice("98", "SYNTHETIC TEST HEAD OFFICE", OfficeType.HEAD_OFFICE);
        fieldOffice = syntheticOffice("99", "SYNTHETIC TEST REGIONAL OFFICE", OfficeType.REGIONAL_OFFICE);
        dept = departments.save(new Department("LC" + seq, "LC Dept " + seq));
        designation = designations.save(new Designation("LC Officer " + seq));
        maker = emp("LCM", headOffice); admin = emp("LCA", headOffice); hod = emp("LCH", headOffice); hoEmp1 = emp("LCP", headOffice); hoEmp2 = emp("LCQ", headOffice);
        rm = emp("LCR", fieldOffice); fieldEmp = emp("LCF", fieldOffice); outsider = emp("LCX", headOffice);
        assign("HOD", hod, dept, null); assign("REGIONAL_MANAGER", rm, null, fieldOffice);
        pickFreePeriod();
    }

    private RegionalOffice syntheticOffice(String code, String name, OfficeType type) {
        return offices.findByCode(code).map(o -> {
            if (!name.equals(o.getName())) throw new IllegalStateException("office code " + code + " exists and is not the synthetic test fixture (" + o.getName() + ") - refusing to use genuine organisational data");
            return o;
        }).orElseGet(() -> { RegionalOffice o = new RegionalOffice(code, name, "Synthetic State", CityClass.X, true); o.setOfficeType(type); return offices.save(o); });
    }

    protected Employee emp(String prefix, RegionalOffice office) {
        Employee e = new Employee("EMP-" + prefix + "-" + seq, "Late", prefix, prefix.toLowerCase() + seq + "@example.com", LocalDate.of(2010, 1, 1), dept, designation);
        e.setCpfAcNo(prefix + seq);
        e.setPanNumber("ZT" + prefix.charAt(2) + (char) ('A' + seq % 26) + (char) ('A' + (seq / 26) % 26) + String.format("%04d", (seq / 676) % 10_000) + "Z");
        e.setRegionalOffice(office);
        return employees.save(e);
    }

    protected void assign(String role, Employee holder, Department d, RegionalOffice o) {
        tx.executeWithoutResult(s -> {
            var a = new EmployeeFunctionalRoleAssignment(functionalRoles.findByRoleCode(role).orElseThrow(), holder, "LC-TEST/" + seq, LocalDate.of(2000, 1, 1), LocalDate.of(2000, 1, 1));
            if (d != null) a.setDepartment(d);
            if (o != null) a.setOffice(o);
            assignmentIds.add(assignments.saveAndFlush(a).getId());
        });
    }

    /** Removes this fixture's functional-role assignments (they are global lookups: a leftover HoD / RM must never influence another test or real routing). */
    protected void removeAssignments() {
        for (java.util.UUID id : assignmentIds) jdbc.update("delete from employee_functional_role_assignment where assignment_id = ?", id);
        assignmentIds.clear();
    }

    /** A payroll month, in the distant past, with no cycle yet (months 2-12 so the whole period lies in one calendar year). */
    protected void pickFreePeriod() {
        for (int y = 1900 + (seq % 60), guard = 0; guard < 4000; guard++) {
            int m = 2 + (guard % 11);
            if (m == 2) y++;
            LocalDate end = LocalDate.of(y, m, 25), start = end.minusMonths(1).withDayOfMonth(26);
            // free = no cycle AND no automatic penalty left behind by an earlier (cycle-less) test
            if (cycleRepo.findByPayrollYearAndPayrollMonth(y, m).isEmpty()
                    && count("select count(*) from leave_ledger_entries where source = 'AUTO_LATE_DEDUCTION' and entry_date between ? and ?", java.sql.Date.valueOf(start.minusDays(1)), java.sql.Date.valueOf(end.plusDays(1))) == 0) {
                year = y; month = m; periodEnd = end; periodStart = start;
                return;
            }
        }
        throw new IllegalStateException("no free payroll period");
    }

    protected void balance(Employee e, int forYear) {
        tx.executeWithoutResult(s -> balances.saveAndFlush(new LeaveBalance(e, cl, forYear, new BigDecimal("8"))));
    }

    /** A penalty produced by the REAL automatic engine (0.5 CL, or LWP when the employee has no CL / EL balance). */
    protected Long penalty(Employee e, LocalDate day) {
        return tx.execute(s -> {
            DailyAttendance a = attendance.saveAndFlush(new DailyAttendance(e, day, AttendanceStatus.PRESENT));
            penaltyEngine.debitForUnauthorizedAttendance(e, a);
            attendance.saveAndFlush(a);
            return ledger.findByRelatedDailyAttendanceIdAndSource(a.getId(), LeaveLedgerSource.AUTO_LATE_DEDUCTION).orElseThrow().getId();
        });
    }

    protected LocalDate day(int offsetFromStart) { return periodStart.plusDays(offsetFromStart); }
    protected int count(String sql, Object... args) { return jdbc.queryForObject(sql, Integer.class, args); }
}
