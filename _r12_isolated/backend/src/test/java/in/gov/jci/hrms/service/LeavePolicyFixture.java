package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.LeaveApplicationRequest;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.mockito.ArgumentMatchers.any;

/**
 * Shared, self-contained fixture of the JCI leave-policy integration tests: synthetic Department / Designation / employees (with their PIMS employment
 * category, gender, date of birth, children), the REAL leave workflow (create / submit / sanction / cancel) with only the organisation-dependent collaborators
 * replaced (the sanction-route snapshot and the link-officer check - both have their own dedicated tests), and helpers for documents and attendance.
 * No genuine organisational data is read; every row is synthetic and uniquely named.
 */
public abstract class LeavePolicyFixture {
    private static final AtomicInteger SEQ = new AtomicInteger((int) (System.currentTimeMillis() % 300_000));
    /** A Monday far from every other test's dates. */
    protected static final LocalDate BASE = LocalDate.of(2041, 3, 4);

    @Autowired protected LeaveApplicationService leaveService; @Autowired protected LeavePolicyService policy; @Autowired protected LeavePolicyWorkflowService workflow;
    @Autowired protected LeaveApplicationRepository applications; @Autowired protected LeaveBalanceRepository balances; @Autowired protected LeaveTypeRepository leaveTypes;
    @Autowired protected EmployeeRepository employees; @Autowired protected DepartmentRepository departments; @Autowired protected DesignationRepository designations;
    @Autowired protected GradeScaleMasterRepository gradeScales; @Autowired protected EmployeeEmploymentCategoryRepository categories; @Autowired protected VendorMasterRepository vendors; @Autowired protected EmployeeDependentRepository dependents;
    @Autowired protected LeaveSanctionAuthorityResolver realResolver; @Autowired protected LeaveLinkOfficerService realLinkOfficer;
    @Autowired protected PlatformTransactionManager txm; @Autowired protected JdbcTemplate jdbc;

    protected TransactionTemplate tx; protected int seq; protected Department dept; protected Designation designation; protected Employee approver;
    protected LeaveSanctionAuthorityResolver routeMock; protected LeaveLinkOfficerService linkMock;

    @BeforeEach protected void buildPolicyFixture() {
        tx = new TransactionTemplate(txm); seq = SEQ.incrementAndGet();
        dept = departments.save(new Department("LP" + seq, "LP Dept " + seq)); designation = designations.save(new Designation("LP Officer " + seq));
        approver = employee("LPA", Gender.MALE, EmploymentCategory.REGULAR, LocalDate.of(2000, 1, 1), LocalDate.of(1970, 1, 1));
        routeMock = Mockito.mock(LeaveSanctionAuthorityResolver.class); linkMock = Mockito.mock(LeaveLinkOfficerService.class);
        Mockito.when(routeMock.snapshot(any(LeaveApplication.class))).thenAnswer(inv -> {
            LeaveApplication a = inv.getArgument(0);
            return new LeaveSanctionAuthorityResolver.Resolution(a.getEmployee(), null, null, null, new LeaveSanctionAuthorityResolver.Authority(approver, null, null, "TEST"), List.of(),
                    List.of(new LeaveSanctionAuthorityResolver.RouteNode(approver, null, "SANCTIONING_AUTHORITY")));
        });
        leaveService.setSanctionAuthorityResolver(routeMock); leaveService.setLeaveLinkOfficerService(linkMock);
    }

    @AfterEach protected void restorePolicyFixture() { leaveService.setSanctionAuthorityResolver(realResolver); leaveService.setLeaveLinkOfficerService(realLinkOfficer); }

    // ---- people --------------------------------------------------------------------------------------------------------------------------------------

    protected Employee employee(String prefix, Gender gender, EmploymentCategory category, LocalDate joining, LocalDate dob) {
        Employee e = new Employee("EMP-" + prefix + "-" + seq, "Policy", prefix, prefix.toLowerCase() + seq + "@example.com", joining, dept, designation);
        e.setCpfAcNo(prefix + seq); e.setGender(gender); e.setDateOfBirth(dob);
        e.setPanNumber(nextPan());
        e = employees.save(e);
        if (category != null) { Employee saved = e; tx.executeWithoutResult(s -> categories.saveAndFlush(categoryRow(saved, category, joining))); }
        return e;
    }

    /** A category row satisfying the PIMS data constraints of each category (contract dates, daily wage, a synthetic vendor). */
    private EmployeeEmploymentCategory categoryRow(Employee e, EmploymentCategory category, LocalDate joining) {
        EmployeeEmploymentCategory row = new EmployeeEmploymentCategory(e, category);
        switch (category) {
            case CONTRACTUAL -> { row.setFixedLumpSumMonthly(new BigDecimal("30000")); row.setContractStartDate(joining); row.setContractEndDate(joining.plusYears(30)); }
            case CASUAL -> row.setDailyWageRate(new BigDecimal("500"));
            case OUTSOURCED -> { row.setVendor(vendors.getReferenceById(syntheticVendor())); row.setMonthlyCtc(new BigDecimal("25000")); }
            default -> { }
        }
        return row;
    }

    private Long syntheticVendorId;
    private Long syntheticVendor() {
        return jdbc.queryForObject("INSERT INTO vendor_master (vendor_code, vendor_name, contract_start_date, contract_end_date) VALUES (?, ?, DATE '2000-01-01', DATE '2099-12-31') RETURNING id", Long.class, "LPV" + seq + "-" + System.nanoTime() % 100000, "Synthetic Vendor " + seq);
    }

    private static final AtomicInteger PAN = new AtomicInteger((int) (System.nanoTime() % 5_000_000));
    /** A syntactically valid, globally unique synthetic PAN (5 letters, 4 digits, 1 letter). */
    private static String nextPan() {
        int n = PAN.incrementAndGet();
        return "ZP" + (char) ('A' + (n / 10_000 / 676) % 26) + (char) ('A' + (n / 10_000 / 26) % 26) + (char) ('A' + (n / 10_000) % 26) + String.format("%04d", n % 10_000) + "Q";
    }

    /** A REGULAR employee whose designation carries the STAFF (non-executive) grade scale S1 - authoritative cadre for staff-level rules. */
    protected Employee staff(String prefix, Gender gender) {
        Designation staffDesignation = new Designation("LP Staff " + seq + prefix);
        staffDesignation.setGradeScale(gradeScales.findByScaleCode("S1").orElseThrow());
        Designation saved = designations.save(staffDesignation);
        Designation previous = designation; designation = saved;
        try { return regular(prefix, gender); } finally { designation = previous; }
    }

    /** A REGULAR employee born so that retirement (58) lies far beyond every date of these tests. */
    protected Employee young(String prefix, Gender gender) {
        return employee(prefix, gender, EmploymentCategory.REGULAR, LocalDate.of(2010, 1, 1), LocalDate.of(2006, 6, 15));
    }

    protected Employee regular(String prefix, Gender gender) { return employee(prefix, gender, EmploymentCategory.REGULAR, LocalDate.of(2010, 1, 1), LocalDate.of(1985, 6, 15)); }

    protected Long child(Employee parent, LocalDate dob, FamilyRelationshipType type) {
        return tx.execute(s -> { EmployeeDependent d = new EmployeeDependent(parent, "Child " + dob, type, true, false); d.setDateOfBirth(dob); return dependents.saveAndFlush(d).getId(); });
    }

    // ---- applications --------------------------------------------------------------------------------------------------------------------------------

    protected LeaveType type(String code) { return leaveTypes.findByCode(code).orElseThrow(); }

    protected static BigDecimal calendarDays(LocalDate start, LocalDate end) { return BigDecimal.valueOf(end.toEpochDay() - start.toEpochDay() + 1); }

    protected static BigDecimal weekdays(LocalDate start, LocalDate end) {
        long n = 0; for (LocalDate d = start; !d.isAfter(end); d = d.plusDays(1)) if (d.getDayOfWeek() != DayOfWeek.SATURDAY && d.getDayOfWeek() != DayOfWeek.SUNDAY) n++;
        return BigDecimal.valueOf(n);
    }

    protected static Map<String, Object> details(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>(); for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]); return m;
    }

    /** Creates a DRAFT through the real service (the rules run here). The server-computed day count is passed as totalDays. */
    protected Long create(Employee e, String code, LocalDate start, LocalDate end, Map<String, Object> details) {
        BigDecimal days = "CL".equals(code) ? weekdays(start, end) : calendarDays(start, end);
        return leaveService.create(new LeaveApplicationRequest(e.getId(), type(code).getId(), start, end, days, "policy test", null, false, null, null, null, null, null, null, null, null, null, details),
                e.getId(), true).id();
    }

    /** A pending application: it counts against every limit (drafts do not). */
    protected Long live(Employee e, String code, LocalDate start, LocalDate end, Map<String, Object> details) { Long id = create(e, code, start, end, details); leaveService.submit(id); return id; }

    protected void submit(Long id) { leaveService.submit(id); }
    protected void sanction(Long id) { leaveService.sanction(id, "sanctioned in test", null); }
    protected LeaveApplication load(Long id) { return applications.findById(id).orElseThrow(); }
    protected int count(String sql, Object... args) { return jdbc.queryForObject(sql, Integer.class, args); }

    protected void balance(Employee e, String code, int year, String credited) {
        tx.executeWithoutResult(s -> balances.saveAndFlush(new LeaveBalance(e, type(code), year, new BigDecimal(credited))));
    }

    protected LeaveBalance balanceRow(Employee e, String code, int year) { return balances.findByEmployeeIdAndLeaveTypeIdAndYear(e.getId(), type(code).getId(), year).orElse(null); }

    // ---- documents & attendance ----------------------------------------------------------------------------------------------------------------------

    protected Long document(Employee owner) {
        return jdbc.queryForObject("INSERT INTO employee_documents (employee_id, document_category, document_title, file_s3_key, mime_type) VALUES (?, 'OTHER', ?, ?, 'application/pdf') RETURNING id",
                Long.class, owner.getId(), "policy evidence", "test/policy/" + owner.getId() + "/" + System.nanoTime() + ".pdf");
    }

    /** Attaches and verifies (as HR) one document of the given evidence type. */
    protected void evidence(Long applicationId, Employee applicant, String evidenceType, Employee verifier) {
        var ev = workflow.attachEvidence(applicationId, evidenceType, document(applicant), applicant.getId());
        workflow.verifyEvidence(applicationId, ev.id(), true, "ok", verifier.getId());
    }

    protected void attendance(Employee e, LocalDate date, String detailStatus, int minutes) {
        jdbc.update("INSERT INTO daily_attendance (employee_id, attendance_date, status, detail_status, total_work_minutes) VALUES (?, ?, 'PRESENT', ?, ?)", e.getId(), java.sql.Date.valueOf(date), detailStatus, minutes);
    }
}
