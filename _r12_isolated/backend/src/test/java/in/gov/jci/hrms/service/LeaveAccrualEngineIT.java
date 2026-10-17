package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.EmployeeRequest;
import in.gov.jci.hrms.dto.EmployeeResponse;
import in.gov.jci.hrms.entity.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The Leave accrual engine on a disposable PostgreSQL: Employee Code activation -> initial credit from the DOJ, CL/RH Leave Card credits, the 1-Jan / 1-Jul cycles, EL/HPL adjustments,
 * the EL buffer lifecycle, idempotency, concurrency, migrated-employee protection, category eligibility, DOJ correction and failure visibility. All employees are synthetic.
 */
@SpringBootTest
class LeaveAccrualEngineIT extends LeavePolicyFixture {

    @Autowired EmployeeService employeeService; @Autowired LeaveInitialCreditService initial; @Autowired LeaveAccrualOrchestrator orchestrator; @Autowired StatutoryLeaveAccrualService accrual;
    @Autowired LeaveCreditCorrectionService correction; @Autowired LeaveCreditPostingService postings;

    private static final LocalDate DOJ_20_SEP = LocalDate.of(2026, 9, 20);

    // ---- helpers -------------------------------------------------------------------------------------------------------------------------------

    /** A synthetic joiner whose onboarding produced an initialization request (what the outbox row written with the employee is). */
    private Employee joiner(String prefix, LocalDate doj, EmploymentCategory category) {
        Employee e = employee(prefix, Gender.MALE, category, doj, LocalDate.of(1990, 5, 5));
        jdbc.update("insert into leave_initialization_requests(employee_id, employee_code) values (?, ?)", e.getId(), e.getEmployeeCode());
        return e;
    }

    private BigDecimal posted(Employee e, String code, String period) {
        List<BigDecimal> v = jdbc.queryForList("select p.credit_days from leave_credit_postings p join leave_types t on t.id = p.leave_type_id where p.employee_id = ? and t.code = ? and p.period_key = ?", BigDecimal.class,
                e.getId(), code, period);
        return v.isEmpty() ? null : v.get(0);
    }

    private int postings(Employee e) { return count("select count(*) from leave_credit_postings where employee_id = ?", e.getId()); }

    private int ledger(Employee e, String source) { return count("select count(*) from leave_ledger_entries where employee_id = ? and source = ?", e.getId(), source); }

    private String requestStatus(Employee e) { return jdbc.queryForObject("select status from leave_initialization_requests where employee_id = ?", String.class, e.getId()); }

    /** A verified (UNIFIED_ACTIVE) EL/HPL projection row - what the take-on exercise / an earlier credit leaves behind. */
    private LeaveBalance unified(Employee e, String code, int year, String credited) {
        LeaveBalance b = new LeaveBalance(e, type(code), year, new BigDecimal(credited));
        b.setAuthorityState(LeaveAuthorityState.UNIFIED_ACTIVE);
        return tx.execute(s -> balances.saveAndFlush(b));
    }

    private BigDecimal expectedLeaveCard(int annual, int eligibleDays, int daysInYear) {
        return new BigDecimal(annual * eligibleDays).divide(new BigDecimal(daysInYear), 10, java.math.RoundingMode.HALF_UP).setScale(0, java.math.RoundingMode.HALF_UP);
    }

    // ---- 1. onboarding -> Employee Code -> ALMS activation ------------------------------------------------------------------------------------

    @Test void onboardingPersistsTheEmployeeCode_theOutboxRequestAndTheInitialCredits_fromTheDateOfJoining() {
        EmployeeRequest request = request("ON1", DOJ_20_SEP);
        Long[] id = new Long[1];
        new TransactionTemplate(txm).executeWithoutResult(s -> {
            EmployeeResponse created = employeeService.create(request);          // the code is generated and persisted here; the event is published in this transaction
            id[0] = created.id();
            categories.saveAndFlush(new EmployeeEmploymentCategory(employees.getReferenceById(created.id()), EmploymentCategory.REGULAR));   // onboarding saves the category in the same transaction
        });
        Employee e = employees.findById(id[0]).orElseThrow();
        assertThat(requestStatus(e)).isEqualTo("POSTED");
        assertThat(posted(e, "EL", "JUL_DEC_2026")).isEqualByComparingTo("7.5");
        assertThat(posted(e, "HPL", "JUL_DEC_2026")).isEqualByComparingTo("5");
        BigDecimal cl = expectedLeaveCard(8, 103, 365), rh = expectedLeaveCard(2, 103, 365);
        assertThat(posted(e, "CL", "CY_2026")).isEqualByComparingTo(cl);
        assertThat(posted(e, "RH", "CY_2026")).isEqualByComparingTo(rh);
        System.out.println("ACCEPTANCE 20-09-2026 via onboarding: EL=7.5 HPL=5 CL=" + cl + " RH=" + rh);

        // the ledger is the source of the projections; the entitlement date is the DOJ, the posting time is real
        assertThat(jdbc.queryForObject("select entry_date from leave_ledger_entries where employee_id = ? and leave_type_id = ? and source = 'INITIAL_JOINING_CREDIT'", java.sql.Date.class, e.getId(), type("EL").getId()).toLocalDate()).isEqualTo(DOJ_20_SEP);
        assertThat(jdbc.queryForObject("select date_of_joining from leave_credit_postings where employee_id = ? and period_key = 'JUL_DEC_2026' and leave_type_id = ?", java.sql.Date.class, e.getId(), type("EL").getId()).toLocalDate()).isEqualTo(DOJ_20_SEP);
        LeaveBalance el = balances.findByEmployeeIdAndLeaveTypeIdAndYear(e.getId(), type("EL").getId(), 2026).orElseThrow();
        assertThat(el.getAuthorityState()).isEqualTo(LeaveAuthorityState.UNIFIED_ACTIVE);
        assertThat(el.getPermanentBalance()).isEqualByComparingTo("7.5");
        assertThat(jdbc.queryForObject("select post_balance from leave_ledger_entries where employee_id = ? and leave_type_id = ? and source = 'INITIAL_JOINING_CREDIT'", BigDecimal.class, e.getId(), type("EL").getId())).isEqualByComparingTo("7.5");
        assertThat(balances.findByEmployeeIdAndLeaveTypeIdAndYear(e.getId(), type("CL").getId(), 2026).orElseThrow().getAuthorityState()).as("CL is a Leave Card entitlement, not statutory accumulation").isEqualTo(LeaveAuthorityState.LEGACY);
        assertThat(count("select count(*) from leave_accrual_audit_events where subject_employee_id = ? and event_type in ('ONBOARDING_ACTIVATION','INITIAL_CREDIT_POSTED','INITIALIZATION_COMPLETED')", e.getId())).isGreaterThanOrEqualTo(6);

        // a rolled-back onboarding leaves no request, no credit
        Long[] rolledBack = new Long[1];
        new TransactionTemplate(txm).executeWithoutResult(s -> { rolledBack[0] = employeeService.create(request("ON2", DOJ_20_SEP)).id(); s.setRollbackOnly(); });
        assertThat(count("select count(*) from leave_initialization_requests where employee_id = ?", rolledBack[0])).isZero();
        assertThat(count("select count(*) from leave_credit_postings where employee_id = ?", rolledBack[0])).isZero();
    }

    private EmployeeRequest request(String prefix, LocalDate doj) {
        int n = ++seqCounter;
        return new EmployeeRequest(Salutation.MR, prefix + "First" + n, null, prefix + "Last" + n, Gender.MALE, LocalDate.of(1992, 2, 2), MaritalStatus.SINGLE, null, "Indian", null,
                "QW" + (char) ('A' + n % 26) + (char) ('A' + (n / 26) % 26) + (char) ('A' + (n / 676) % 26) + String.format("%04d", 1000 + n % 9000) + "K", null, null, null,
                prefix.toLowerCase() + n + "." + System.nanoTime() + "@example.com", null, "9" + String.format("%09d", System.nanoTime() % 1_000_000_000L), null, doj, dept.getId(), designation.getId(),
                null, null, null, EmployeeStatus.ACTIVE, false, null, null, null, null, null, null, null, null, null, null, null);
    }

    private static int seqCounter = 0;

    // ---- 2. delayed Employee Code / retry / concurrency ---------------------------------------------------------------------------------------

    @Test void delayedEmployeeCode_doesNotChangeTheEntitlement_postingRecordsBothDates() {
        Employee e = joiner("DL", DOJ_20_SEP, EmploymentCategory.REGULAR);
        var out = initial.activate(e.getId(), LocalDate.of(2026, 10, 10), "ONBOARDING", "test");     // code generated three weeks after the DOJ
        assertThat(out.status()).isEqualTo("POSTED");
        assertThat(posted(e, "EL", "JUL_DEC_2026")).isEqualByComparingTo("7.5");
        assertThat(posted(e, "HPL", "JUL_DEC_2026")).isEqualByComparingTo("5");
        assertThat(posted(e, "CL", "CY_2026")).isEqualByComparingTo(expectedLeaveCard(8, 103, 365));
        assertThat(jdbc.queryForObject("select trigger_date from leave_credit_postings where employee_id = ? and period_key = 'JUL_DEC_2026' and leave_type_id = ?", java.sql.Date.class, e.getId(), type("EL").getId()).toLocalDate()).isEqualTo(LocalDate.of(2026, 10, 10));
        assertThat(jdbc.queryForObject("select effective_date from leave_credit_postings where employee_id = ? and period_key = 'JUL_DEC_2026' and leave_type_id = ?", java.sql.Date.class, e.getId(), type("EL").getId()).toLocalDate()).isEqualTo(DOJ_20_SEP);
        assertThat(postings(e)).as("no later period had begun: exactly the four initial credits").isEqualTo(4);
    }

    @Test void codeGeneratedAfterAHalfYearBoundary_alsoReceivesTheFullCreditOfThePeriodsThatAlreadyStarted() {
        Employee e = joiner("LT", LocalDate.of(2026, 12, 31), EmploymentCategory.REGULAR);
        initial.activate(e.getId(), LocalDate.of(2027, 1, 3), "ONBOARDING", "test");
        assertThat(posted(e, "EL", "JUL_DEC_2026")).as("no completed month left in the half-year").isEqualByComparingTo("0");
        assertThat(posted(e, "HPL", "JUL_DEC_2026")).isEqualByComparingTo("0");
        assertThat(posted(e, "CL", "CY_2026")).isEqualByComparingTo("0");
        assertThat(posted(e, "EL", "JAN_JUN_2027")).as("the 1-Jan-2027 cycle ran before the employee existed").isEqualByComparingTo("15");
        assertThat(posted(e, "HPL", "JAN_JUN_2027")).isEqualByComparingTo("10");
        assertThat(posted(e, "CL", "CY_2027")).isEqualByComparingTo("8");
        assertThat(posted(e, "RH", "CY_2027")).isEqualByComparingTo("2");
        // and the employee is a normal member of the next regular cycle without duplicates
        orchestrator.runDue(LocalDate.of(2027, 1, 1), "SCHEDULER", "test");
        assertThat(postings(e)).isEqualTo(8);
    }

    @Test void deliveredTwice_oneCreditPerHead_andRestartRetrySafe() {
        Employee e = joiner("RT", DOJ_20_SEP, EmploymentCategory.REGULAR);
        assertThat(initial.activate(e.getId(), LocalDate.of(2026, 9, 21), "ONBOARDING", "test").status()).isEqualTo("POSTED");
        var again = initial.activate(e.getId(), LocalDate.of(2026, 9, 21), "ONBOARDING", "test");
        assertThat(again.status()).isEqualTo("POSTED");
        assertThat(again.message()).isEqualTo("already processed");
        assertThat(postings(e)).isEqualTo(4);
        assertThat(ledger(e, "INITIAL_JOINING_CREDIT")).isEqualTo(4);
        // a restart re-processes the still-listed request (as if the status update had been lost): the postings themselves refuse the duplicate
        jdbc.update("update leave_initialization_requests set status = 'PENDING' where employee_id = ?", e.getId());
        assertThat(initial.retryDue(0, LocalDate.of(2026, 9, 22))).isGreaterThanOrEqualTo(1);
        assertThat(postings(e)).isEqualTo(4);
        assertThat(ledger(e, "INITIAL_JOINING_CREDIT")).isEqualTo(4);
        assertThat(requestStatus(e)).isEqualTo("POSTED");
        assertThat(count("select count(*) from leave_accrual_audit_events where subject_employee_id = ? and event_type = 'DUPLICATE_SUPPRESSED'", e.getId())).isGreaterThanOrEqualTo(4);
    }

    @Test void concurrentInitialization_singleWinnerPerHead() throws Exception {
        Employee e = joiner("CC", DOJ_20_SEP, EmploymentCategory.REGULAR);
        ExecutorService pool = Executors.newFixedThreadPool(4);
        List<Callable<String>> calls = new ArrayList<>();
        for (int i = 0; i < 4; i++) calls.add(() -> initial.activate(e.getId(), LocalDate.of(2026, 9, 21), "ONBOARDING", "t").status());
        for (Future<String> f : pool.invokeAll(calls)) assertThat(f.get()).isIn("POSTED");
        pool.shutdown();
        assertThat(postings(e)).isEqualTo(4);
        assertThat(ledger(e, "INITIAL_JOINING_CREDIT")).isEqualTo(4);
        assertThat(balances.findByEmployeeIdAndLeaveTypeIdAndYear(e.getId(), type("EL").getId(), 2026).orElseThrow().getPermanentBalance()).isEqualByComparingTo("7.5");
    }

    /** The acceptance case, with the literal expected numbers: DOJ 20-09-2026 => CL 2, RH 1, EL 7.5, HPL 5 - whenever the Employee Code is generated. */
    @Test void acceptance_dojTwentiethSeptember_exactCredits_identicalForAnyCodeGenerationDate() {
        LocalDate[] codeGeneratedOn = {LocalDate.of(2026, 9, 20), LocalDate.of(2026, 9, 24), LocalDate.of(2026, 10, 10), LocalDate.of(2026, 12, 31)};
        int i = 0;
        for (LocalDate generated : codeGeneratedOn) {
            Employee e = joiner("AC" + (i++), DOJ_20_SEP, EmploymentCategory.REGULAR);
            assertThat(initial.activate(e.getId(), generated, "ONBOARDING", "test").status()).isEqualTo("POSTED");
            assertThat(posted(e, "CL", "CY_2026")).as("CL, code generated " + generated).isEqualByComparingTo("2");
            assertThat(posted(e, "RH", "CY_2026")).as("RH, code generated " + generated).isEqualByComparingTo("1");
            assertThat(posted(e, "EL", "JUL_DEC_2026")).as("EL, code generated " + generated).isEqualByComparingTo("7.5");
            assertThat(posted(e, "HPL", "JUL_DEC_2026")).as("HPL, code generated " + generated).isEqualByComparingTo("5");
            assertThat(jdbc.queryForObject("select effective_date from leave_credit_postings where employee_id = ? and period_key = 'JUL_DEC_2026' and leave_type_id = ?", java.sql.Date.class, e.getId(), type("EL").getId()).toLocalDate())
                    .as("the entitlement basis is the DOJ, not " + generated).isEqualTo(DOJ_20_SEP);
            assertThat(jdbc.queryForObject("select trigger_date from leave_credit_postings where employee_id = ? and period_key = 'JUL_DEC_2026' and leave_type_id = ?", java.sql.Date.class, e.getId(), type("EL").getId()).toLocalDate()).isEqualTo(generated);
        }
    }

    /** HPL has no ceiling: a very large balance is credited in full and the EL buffer reconciliation never touches it. */
    @Test void hplAccumulatesWithoutLimit_elBufferReconciliationDoesNotTouchIt() {
        Employee e = joiner("HU", LocalDate.of(2015, 1, 1), EmploymentCategory.REGULAR);
        unified(e, "HPL", 2028, "500"); unified(e, "EL", 2028, "10");
        orchestrator.runDue(LocalDate.of(2029, 1, 1), "SCHEDULER", "test");
        assertThat(balances.findByEmployeeIdAndLeaveTypeIdAndYear(e.getId(), type("HPL").getId(), 2029)).isPresent();
        orchestrator.reconcileBuffers(LocalDate.of(2029, 6, 30), "SCHEDULER", "test");
        LeaveBalance hpl = balances.findByEmployeeIdAndLeaveTypeIdAndYear(e.getId(), type("HPL").getId(), 2029).orElseThrow();
        assertThat(hpl.getBufferDays()).isEqualByComparingTo("0");
        assertThat(hpl.getPermanentBalance()).as("HPL carried forward without any ceiling: > 300").isGreaterThan(new BigDecimal("300"));
        assertThat(count("select count(*) from leave_ledger_entries l join leave_types t on t.id = l.leave_type_id where l.employee_id = ? and t.code = 'HPL' and l.source in ('EL_BUFFER_LAPSE','EL_BUFFER_RECONCILIATION')", e.getId())).isZero();
    }

    // ---- 3. boundary joining dates ----------------------------------------------------------------------------------------------------------

    @Test void boundaryJoiningDates_throughTheEngine() {
        record Case(String prefix, LocalDate doj, String el, String hpl) { }
        for (Case c : List.of(new Case("B1", LocalDate.of(2026, 9, 1), "10", "6.6667"), new Case("B2", LocalDate.of(2026, 9, 2), "7.5", "5"), new Case("B3", LocalDate.of(2026, 7, 20), "12.5", "8.3333"))) {
            Employee e = joiner(c.prefix(), c.doj(), EmploymentCategory.REGULAR);
            initial.activate(e.getId(), c.doj().plusDays(3), "ONBOARDING", "test");
            assertThat(posted(e, "EL", "JUL_DEC_2026")).as("EL " + c.doj()).isEqualByComparingTo(c.el());
            assertThat(posted(e, "HPL", "JUL_DEC_2026")).as("HPL " + c.doj()).isEqualByComparingTo(c.hpl());
        }
        // 1 July: the whole half-year - and the regular 1-July run must NOT credit it a second time
        Employee july = joiner("B4", LocalDate.of(2026, 7, 1), EmploymentCategory.REGULAR);
        initial.activate(july.getId(), LocalDate.of(2026, 7, 4), "ONBOARDING", "test");
        assertThat(posted(july, "EL", "JUL_DEC_2026")).isEqualByComparingTo("15");
        assertThat(posted(july, "HPL", "JUL_DEC_2026")).isEqualByComparingTo("10");
        // the regular 1-July credit of the same half-year is refused by the authoritative posting key (whatever produced the first credit)
        var regular = postings.post(new LeaveCreditPostingService.Posting(july.getId(), "EL", "REGULAR_HALF_YEAR_CREDIT", "JUL_DEC_2026", 2026, new BigDecimal("15"), BigDecimal.ZERO, new BigDecimal("15"),
                LocalDate.of(2026, 7, 1), LocalDate.of(2026, 7, 1), LocalDate.of(2026, 7, 1), "SCHEDULER", "test", "regular half-year credit", null, null, null));
        assertThat(regular.outcome()).isEqualTo(LeaveCreditPostingService.Outcome.ALREADY_POSTED);
        assertThat(count("select count(*) from leave_credit_postings where employee_id = ? and period_key = 'JUL_DEC_2026'", july.getId())).isEqualTo(2);
        assertThat(ledger(july, "EL_SEMI_ANNUAL_ACCRUAL")).isZero();
        assertThat(balances.findByEmployeeIdAndLeaveTypeIdAndYear(july.getId(), type("EL").getId(), 2026).orElseThrow().getPermanentBalance()).isEqualByComparingTo("15");
        // 1 January: full year, and the Jan cycle adds nothing on top
        Employee jan = joiner("B5", LocalDate.of(2027, 1, 1), EmploymentCategory.REGULAR);
        initial.activate(jan.getId(), LocalDate.of(2027, 1, 5), "ONBOARDING", "test");
        assertThat(posted(jan, "CL", "CY_2027")).isEqualByComparingTo("8");
        assertThat(posted(jan, "RH", "CY_2027")).isEqualByComparingTo("2");
        assertThat(posted(jan, "EL", "JAN_JUN_2027")).isEqualByComparingTo("15");
        assertThat(posted(jan, "HPL", "JAN_JUN_2027")).isEqualByComparingTo("10");
        orchestrator.runDue(LocalDate.of(2027, 1, 1), "SCHEDULER", "test");
        orchestrator.runDue(LocalDate.of(2027, 1, 1), "SCHEDULER", "test");
        assertThat(postings(jan)).isEqualTo(4);
        assertThat(ledger(jan, "LEAVE_CARD_ANNUAL_CREDIT") + ledger(jan, "EL_SEMI_ANNUAL_ACCRUAL")).isZero();
    }

    // ---- 4. regular Jan / Jul cycles ----------------------------------------------------------------------------------------------------------

    @Test void januaryAndJulyCycles_onlyTheRightHeads_noCarryForwardOfCl_balancesRolled_idempotent() {
        Employee e = joiner("JJ", DOJ_20_SEP, EmploymentCategory.REGULAR);
        initial.activate(e.getId(), LocalDate.of(2026, 9, 21), "ONBOARDING", "test");
        BigDecimal cl2026 = balances.findByEmployeeIdAndLeaveTypeIdAndYear(e.getId(), type("CL").getId(), 2026).orElseThrow().getCreditedDays();

        LeaveAccrualOrchestrator.RunSummary jan = orchestrator.runDue(LocalDate.of(2027, 1, 1), "SCHEDULER", "test");
        assertThat(jan.failed()).as(jan.exceptions().toString()).isZero();
        assertThat(posted(e, "EL", "JAN_JUN_2027")).isEqualByComparingTo("15");
        assertThat(posted(e, "HPL", "JAN_JUN_2027")).isEqualByComparingTo("10");
        assertThat(posted(e, "CL", "CY_2027")).isEqualByComparingTo("8");
        assertThat(posted(e, "RH", "CY_2027")).isEqualByComparingTo("2");
        LeaveBalance el2027 = balances.findByEmployeeIdAndLeaveTypeIdAndYear(e.getId(), type("EL").getId(), 2027).orElseThrow();
        assertThat(el2027.getPermanentBalance()).as("7.5 carried from 2026 + 15").isEqualByComparingTo("22.5");
        assertThat(ledger(e, "BALANCE_YEAR_CARRY_FORWARD")).isEqualTo(2);
        assertThat(balances.findByEmployeeIdAndLeaveTypeIdAndYear(e.getId(), type("CL").getId(), 2027).orElseThrow().getCreditedDays()).as("CL does not carry forward: 8, not 8 + the 2026 credit").isEqualByComparingTo("8");
        assertThat(balances.findByEmployeeIdAndLeaveTypeIdAndYear(e.getId(), type("CL").getId(), 2026).orElseThrow().getCreditedDays()).isEqualByComparingTo(cl2026);

        orchestrator.runDue(LocalDate.of(2027, 1, 1), "SCHEDULER", "test");                     // the scheduler fires twice
        assertThat(count("select count(*) from leave_credit_postings where employee_id = ? and period_key = 'JAN_JUN_2027'", e.getId())).isEqualTo(2);
        assertThat(balances.findByEmployeeIdAndLeaveTypeIdAndYear(e.getId(), type("EL").getId(), 2027).orElseThrow().getPermanentBalance()).isEqualByComparingTo("22.5");

        orchestrator.runDue(LocalDate.of(2027, 7, 1), "SCHEDULER", "test");
        orchestrator.runDue(LocalDate.of(2027, 7, 1), "HR_RUN", "hr");                          // scheduler + HR retry
        assertThat(posted(e, "EL", "JUL_DEC_2027")).isEqualByComparingTo("15");
        assertThat(posted(e, "HPL", "JUL_DEC_2027")).isEqualByComparingTo("10");
        assertThat(count("select count(*) from leave_credit_postings p join leave_types t on t.id = p.leave_type_id where p.employee_id = ? and t.code in ('CL','RH') and p.period_key = 'CY_2027'", e.getId())).as("1 July credits no CL / RH").isEqualTo(2);
        assertThat(balances.findByEmployeeIdAndLeaveTypeIdAndYear(e.getId(), type("EL").getId(), 2027).orElseThrow().getPermanentBalance()).isEqualByComparingTo("37.5");
        assertThat(balances.findByEmployeeIdAndLeaveTypeIdAndYear(e.getId(), type("CL").getId(), 2027).orElseThrow().getCreditedDays()).isEqualByComparingTo("8");
    }

    @Test void concurrentSchedulerAndHrRun_singlePostingPerEmployeeHeadPeriod() throws Exception {
        Employee e = joiner("CR", LocalDate.of(2020, 1, 1), EmploymentCategory.REGULAR);
        unified(e, "EL", 2027, "50"); unified(e, "HPL", 2027, "20");
        ExecutorService pool = Executors.newFixedThreadPool(3);
        List<Callable<Object>> calls = List.of(() -> orchestrator.runDue(LocalDate.of(2028, 1, 1), "SCHEDULER", "scheduler"), () -> orchestrator.runDue(LocalDate.of(2028, 1, 1), "HR_RUN", "hr"),
                () -> accrual.run(LocalDate.of(2028, 1, 1), null, "HR_RETRY", "hr-retry"));
        for (Future<Object> f : pool.invokeAll(calls)) f.get();
        pool.shutdown();
        assertThat(count("select count(*) from leave_credit_postings where employee_id = ? and period_key = 'JAN_JUN_2028'", e.getId())).isEqualTo(2);
        assertThat(count("select count(*) from statutory_leave_accrual_results where employee_id = ? and cycle_year = 2028", e.getId())).isEqualTo(2);
        assertThat(count("select count(*) from leave_credit_postings where employee_id = ? and period_key = 'CY_2028'", e.getId())).isEqualTo(2);
        assertThat(balances.findByEmployeeIdAndLeaveTypeIdAndYear(e.getId(), type("EL").getId(), 2028).orElseThrow().getPermanentBalance()).as("50 carried + a single 15").isEqualByComparingTo("65");
    }

    // ---- 5. preceding-half-year adjustments -----------------------------------------------------------------------------------------------

    private void eol(Employee e, LocalDate from, LocalDate to) {
        tx.executeWithoutResult(s -> {
            LeaveApplication a = new LeaveApplication(e, type("EOL"), from, to, calendarDays(from, to), "accrual adjustment test");
            a.setStatus(LeaveApplicationStatus.APPROVED); a.setWorkflowStage(LeaveWorkflowStage.SANCTIONED);
            applications.saveAndFlush(a);
        });
    }

    private BigDecimal net(Employee e, String code, int year, int half) {
        return jdbc.queryForObject("select net_credit from statutory_leave_accrual_results where employee_id = ? and leave_type_id = ? and cycle_year = ? and half_year = ?", BigDecimal.class, e.getId(), type(code).getId(), year, half);
    }

    @Test void januaryAdjustments_eolAndDiesNon_elOneTenth_hplOneEighteenth_withTheirOwnCaps() {
        // EOL: 20 days in the preceding half-year -> EL - 2.0, HPL - 20/18
        Employee a = joiner("AD1", LocalDate.of(2015, 1, 1), EmploymentCategory.REGULAR);
        unified(a, "EL", 2026, "100"); unified(a, "HPL", 2026, "100");
        eol(a, LocalDate.of(2026, 8, 1), LocalDate.of(2026, 8, 20));
        // dies-non: nine unauthorised-absence days in a FINALISED attendance period of the preceding half-year -> EL - 0.9, HPL - 0.5
        Employee b = joiner("AD2", LocalDate.of(2015, 1, 1), EmploymentCategory.REGULAR);
        unified(b, "EL", 2026, "100"); unified(b, "HPL", 2026, "100");
        long finalisation = jdbc.queryForObject("insert into attendance_period_finalisations(cycle_year, cycle_month, period_start, period_end, version, status, employee_count, finalised_by_name) "
                + "values (2026, 12, date '2026-11-26', date '2026-12-25', (select coalesce(max(version),0)+1 from attendance_period_finalisations where cycle_year = 2026 and cycle_month = 12), 'FINALISED', 1, 'test') returning id", Long.class);
        for (int d = 1; d <= 9; d++) {
            jdbc.update("insert into attendance_period_snapshot_days(finalisation_id, employee_id, attendance_date, day_class, detail_status, payable_days, unpaid_days, half_pay_days, paid_absence_days) "
                    + "values (?, ?, ?, 'ABSENT', 'ABSENT', 0, 1, 0, 0)", finalisation, b.getId(), java.sql.Date.valueOf(LocalDate.of(2026, 12, d)));
        }
        // sanctioned LWP-type leave is NOT dies-non: a day of ON_LEAVE unpaid changes nothing
        jdbc.update("insert into attendance_period_snapshot_days(finalisation_id, employee_id, attendance_date, day_class, detail_status, payable_days, unpaid_days, half_pay_days, paid_absence_days) "
                + "values (?, ?, ?, 'ON_LEAVE', 'ON_LEAVE', 0, 1, 0, 0)", finalisation, b.getId(), java.sql.Date.valueOf(LocalDate.of(2026, 12, 20)));
        // the cap: the whole half-year on EOL removes at most 15 EL / 10 HPL
        Employee c = joiner("AD3", LocalDate.of(2015, 1, 1), EmploymentCategory.REGULAR);
        unified(c, "EL", 2026, "100"); unified(c, "HPL", 2026, "100");
        eol(c, LocalDate.of(2026, 7, 1), LocalDate.of(2026, 12, 31));

        Employee d = joiner("AD4", LocalDate.of(2015, 1, 1), EmploymentCategory.REGULAR);
        unified(d, "EL", 2026, "100"); unified(d, "HPL", 2026, "100");
        for (LocalDate day = LocalDate.of(2026, 7, 1); !day.isAfter(LocalDate.of(2026, 12, 31)); day = day.plusDays(1)) {
            jdbc.update("insert into attendance_period_snapshot_days(finalisation_id, employee_id, attendance_date, day_class, detail_status, payable_days, unpaid_days, half_pay_days, paid_absence_days) "
                    + "values (?, ?, ?, 'ABSENT', 'ABSENT', 0, 1, 0, 0)", finalisation, d.getId(), java.sql.Date.valueOf(day));
        }
        Employee f = joiner("AD5", LocalDate.of(2015, 1, 1), EmploymentCategory.REGULAR);
        unified(f, "EL", 2026, "100"); unified(f, "HPL", 2026, "100");
        eol(f, LocalDate.of(2026, 8, 1), LocalDate.of(2026, 8, 10));
        for (int day = 1; day <= 10; day++) {
            jdbc.update("insert into attendance_period_snapshot_days(finalisation_id, employee_id, attendance_date, day_class, detail_status, payable_days, unpaid_days, half_pay_days, paid_absence_days) "
                    + "values (?, ?, ?, 'ABSENT', 'ABSENT', 0, 1, 0, 0)", finalisation, f.getId(), java.sql.Date.valueOf(LocalDate.of(2026, 12, day)));
        }
        LeaveAccrualOrchestrator.RunSummary run = orchestrator.runDue(LocalDate.of(2027, 1, 1), "SCHEDULER", "test");
        assertThat(run.failed()).as(jdbc.queryForList("select subject_employee_id, detail from leave_accrual_audit_events where event_type = 'ACCRUAL_EXCEPTION'").toString()).isZero();
        assertThat(net(a, "EL", 2027, 1)).isEqualByComparingTo("13");
        assertThat(net(a, "HPL", 2027, 1)).as("policy 4.2.3(iv): ordinary EOL does NOT reduce HPL").isEqualByComparingTo("10");
        assertThat(jdbc.queryForObject("select reduction_days from statutory_leave_accrual_results where employee_id = ? and leave_type_id = ? and cycle_year = 2027", BigDecimal.class, a.getId(), type("HPL").getId())).isEqualByComparingTo("0");
        assertThat(net(b, "EL", 2027, 1)).isEqualByComparingTo("14.1");
        assertThat(net(b, "HPL", 2027, 1)).isEqualByComparingTo("9.5");
        assertThat(net(c, "EL", 2027, 1)).as("184 EOL days / 10 = 18.4, capped at 15").isEqualByComparingTo("0");
        assertThat(net(c, "HPL", 2027, 1)).as("184 EOL days leave the HPL credit untouched").isEqualByComparingTo("10");
        // dies-non for the whole preceding half-year: HPL 184/18 = 10.2 capped at 10 (net 0), EL 184/10 = 18.4 capped at 15 (net 0)
        assertThat(net(d, "HPL", 2027, 1)).as("HPL maximum reduction 10").isEqualByComparingTo("0");
        assertThat(jdbc.queryForObject("select reduction_days from statutory_leave_accrual_results where employee_id = ? and leave_type_id = ? and cycle_year = 2027", BigDecimal.class, d.getId(), type("HPL").getId())).isEqualByComparingTo("10");
        assertThat(net(d, "EL", 2027, 1)).as("EL maximum reduction 15").isEqualByComparingTo("0");
        // EOL + dies-non together: EL uses both (1/10 of 20 = 2), HPL only the dies-non (1/18 of 10 = 0.5556)
        assertThat(net(f, "EL", 2027, 1)).isEqualByComparingTo("13");
        assertThat(net(f, "HPL", 2027, 1)).isEqualByComparingTo(new BigDecimal("10").subtract(new BigDecimal("10").divide(new BigDecimal("18"), 4, java.math.RoundingMode.HALF_UP)));
        assertThat(jdbc.queryForObject("select reduction_days from statutory_leave_accrual_results where employee_id = ? and leave_type_id = ? and cycle_year = 2027", BigDecimal.class, c.getId(), type("EL").getId())).isEqualByComparingTo("15");
        // July uses the January-June window: the January adjustment does not repeat
        orchestrator.runDue(LocalDate.of(2027, 7, 1), "SCHEDULER", "test");
        assertThat(net(a, "EL", 2027, 2)).isEqualByComparingTo("15");
        assertThat(net(c, "HPL", 2027, 2)).isEqualByComparingTo("10");
    }

    // ---- 6. EL buffer / 300 ceiling ------------------------------------------------------------------------------------------------------------

    @Test void elBuffer_heldSeparately_thenMergedUpToTheCeilingAtHalfYearEnd_excessLapses_idempotent() {
        Employee e = joiner("BF", LocalDate.of(2015, 1, 1), EmploymentCategory.REGULAR);
        unified(e, "EL", 2026, "290");
        orchestrator.runDue(LocalDate.of(2027, 1, 1), "SCHEDULER", "test");
        LeaveBalance row = balances.findByEmployeeIdAndLeaveTypeIdAndYear(e.getId(), type("EL").getId(), 2027).orElseThrow();
        assertThat(row.getPermanentBalance()).isEqualByComparingTo("290");
        assertThat(row.getBufferDays()).as("opening 290 (286-300): the 15-day advance is held in the EL buffer").isEqualByComparingTo("15");

        orchestrator.reconcileBuffers(LocalDate.of(2027, 6, 30), "SCHEDULER", "test");
        orchestrator.reconcileBuffers(LocalDate.of(2027, 6, 30), "HR_RUN", "hr");                   // twice
        row = balances.findByEmployeeIdAndLeaveTypeIdAndYear(e.getId(), type("EL").getId(), 2027).orElseThrow();
        assertThat(row.getPermanentBalance()).as("merged up to the 300 ceiling").isEqualByComparingTo("300");
        assertThat(row.getBufferDays()).isEqualByComparingTo("0");
        assertThat(jdbc.queryForObject("select delta_days from leave_ledger_entries where employee_id = ? and source = 'EL_BUFFER_LAPSE'", BigDecimal.class, e.getId())).as("the excess 5 lapses").isEqualByComparingTo("-5");
        assertThat(count("select count(*) from statutory_leave_reconciliation_runs where employee_id = ? and cycle_year = 2027 and half_year = 1", e.getId())).isEqualTo(1);
    }

    // ---- 7. migrated employees are never initialized from history -------------------------------------------------------------------------------

    @Test void migratedEmployee_hasNoRequest_isNotInitialized_andHisLegacyStatutoryBalanceIsNotCredited() {
        Employee migrated = regular("MG", Gender.MALE);                         // exists with a code and a 2010 DOJ, written directly: no onboarding event
        LeaveBalance legacyEl = new LeaveBalance(migrated, type("EL"), 2026, new BigDecimal("40"));    // LEGACY authority state
        tx.executeWithoutResult(s -> balances.saveAndFlush(legacyEl));
        assertThat(count("select count(*) from leave_initialization_requests where employee_id = ?", migrated.getId())).isZero();
        assertThat(initial.activate(migrated.getId(), LocalDate.of(2026, 9, 21), "HR_RETRY", "hr").status()).isEqualTo("NO_REQUEST");
        initial.retryDue(0, LocalDate.of(2026, 9, 22));
        orchestrator.runDue(LocalDate.of(2027, 1, 1), "SCHEDULER", "test");
        orchestrator.runDue(LocalDate.of(2027, 7, 1), "SCHEDULER", "test");
        assertThat(count("select count(*) from leave_credit_postings where employee_id = ? and event_type = 'INITIAL_JOINING_CREDIT'", migrated.getId())).isZero();
        assertThat(count("select count(*) from leave_credit_postings p join leave_types t on t.id = p.leave_type_id where p.employee_id = ? and t.code in ('EL','HPL')", migrated.getId())).as("no statutory credit until the take-on verifies the balance").isZero();
        assertThat(balances.findByEmployeeIdAndLeaveTypeIdAndYear(migrated.getId(), type("EL").getId(), 2026).orElseThrow().getCreditedDays()).isEqualByComparingTo("40");
        assertThat(balances.findByEmployeeIdAndLeaveTypeIdAndYear(migrated.getId(), type("EL").getId(), 2027)).isEmpty();
    }

    // ---- 8. employment category ------------------------------------------------------------------------------------------------------------------

    @Test void onlyRegularEmployeesReceiveTheRegularEntitlements() {
        for (EmploymentCategory category : List.of(EmploymentCategory.CONTRACTUAL, EmploymentCategory.OUTSOURCED, EmploymentCategory.CASUAL)) {
            Employee e = joiner("CAT" + category.name().substring(0, 3), DOJ_20_SEP, category);
            assertThat(initial.activate(e.getId(), LocalDate.of(2026, 9, 21), "ONBOARDING", "test").status()).isEqualTo("NOT_ELIGIBLE");
            assertThat(postings(e)).as(category.name()).isZero();
            assertThat(requestStatus(e)).isEqualTo("NOT_ELIGIBLE");
        }
    }

    // ---- 9. failure is visible and retryable -----------------------------------------------------------------------------------------------------

    @Test void aFailedInitializationIsRecordedForHrAndRetriedSafely() {
        Employee e = employeeWithoutCategory("FL");
        var first = initial.activate(e.getId(), LocalDate.of(2026, 9, 21), "ONBOARDING", "test");
        assertThat(first.status()).isEqualTo("FAILED");
        assertThat(jdbc.queryForObject("select last_error from leave_initialization_requests where employee_id = ?", String.class, e.getId())).isEqualTo("EMPLOYMENT_CATEGORY_NOT_RECORDED");
        assertThat(postings(e)).isZero();
        assertThat(count("select count(*) from leave_accrual_audit_events where subject_employee_id = ? and event_type = 'INITIALIZATION_FAILED'", e.getId())).isEqualTo(1);
        categories.saveAndFlush(new EmployeeEmploymentCategory(employees.getReferenceById(e.getId()), EmploymentCategory.REGULAR));
        assertThat(initial.retryDue(0, LocalDate.of(2026, 9, 22))).isGreaterThanOrEqualTo(1);
        assertThat(requestStatus(e)).isEqualTo("POSTED");
        assertThat(postings(e)).isEqualTo(4);
    }

    private Employee employeeWithoutCategory(String prefix) {
        Employee e = new Employee("EMP-" + prefix + "-" + seq, "Policy", prefix, prefix.toLowerCase() + seq + "@example.com", DOJ_20_SEP, dept, designation);
        e.setCpfAcNo(prefix + seq); e.setGender(Gender.MALE); e.setDateOfBirth(LocalDate.of(1990, 5, 5)); e.setPanNumber("ZQ" + prefix.charAt(0) + "AB" + String.format("%04d", seq % 10000) + "Q");
        e = employees.save(e);
        jdbc.update("insert into leave_initialization_requests(employee_id, employee_code) values (?, ?)", e.getId(), e.getEmployeeCode());
        return e;
    }

    // ---- 10. Date-of-Joining correction ----------------------------------------------------------------------------------------------------------

    @Test void dojCorrection_beforePosting_usesTheCorrectedDate_afterPosting_raisesARequirementAndNeverRewritesTheLedger() {
        Employee early = joiner("DC1", DOJ_20_SEP, EmploymentCategory.REGULAR);
        correction.onDateOfJoiningChanged(early.getId(), DOJ_20_SEP, LocalDate.of(2026, 9, 1));       // not posted yet: nothing to correct
        assertThat(count("select count(*) from leave_credit_correction_requirements where employee_id = ?", early.getId())).isZero();
        jdbc.update("update employees set date_of_joining = date '2026-09-01' where id = ?", early.getId());
        initial.activate(early.getId(), LocalDate.of(2026, 9, 21), "ONBOARDING", "test");
        assertThat(posted(early, "EL", "JUL_DEC_2026")).as("the corrected DOJ (01-Sep) is used").isEqualByComparingTo("10");

        Employee posted = joiner("DC2", DOJ_20_SEP, EmploymentCategory.REGULAR);
        initial.activate(posted.getId(), LocalDate.of(2026, 9, 21), "ONBOARDING", "test");
        int ledgerBefore = count("select count(*) from leave_ledger_entries where employee_id = ?", posted.getId());
        correction.onDateOfJoiningChanged(posted.getId(), DOJ_20_SEP, LocalDate.of(2026, 9, 1));      // entitlement WOULD change (EL 7.5 -> 10)
        assertThat(count("select count(*) from leave_credit_correction_requirements where employee_id = ? and status = 'PENDING'", posted.getId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("select expected_credits from leave_credit_correction_requirements where employee_id = ?", String.class, posted.getId())).contains("EL|JUL_DEC_2026=10");
        assertThat(count("select count(*) from leave_ledger_entries where employee_id = ?", posted.getId())).as("no ledger rewrite").isEqualTo(ledgerBefore);
        assertThat(posted(posted, "EL", "JUL_DEC_2026")).isEqualByComparingTo("7.5");
        correction.onDateOfJoiningChanged(posted.getId(), DOJ_20_SEP, LocalDate.of(2026, 9, 21));     // 21-Sep gives the same completed months: no change of entitlement
        assertThat(count("select count(*) from leave_credit_correction_requirements where employee_id = ? and corrected_doj = date '2026-09-21'", posted.getId())).isEqualTo(0);
        assertThat(count("select count(*) from leave_accrual_audit_events where subject_employee_id = ? and event_type = 'DOJ_CORRECTION_REQUIRED'", posted.getId())).isEqualTo(1);
        // the authoritative posting rows and the ledger are immutable in the database
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.update("update leave_credit_postings set credit_days = 99 where employee_id = ?", posted.getId())).hasMessageContaining("LEAVE_CREDIT_POSTING_IMMUTABLE");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.update("delete from leave_ledger_entries where employee_id = ?", posted.getId())).hasMessageContaining("immutable");
    }
}
