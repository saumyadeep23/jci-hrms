package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.ServiceBookEventResponse;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.LeaveBalanceReconciliationRepository;
import in.gov.jci.hrms.service.LeavePolicyGovernanceService.ProposalRequest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Gate C - Leave -> Service Book, against the isolated PostgreSQL 16 (Testcontainers, jcihrms_it_*). Every employee, leave type and rule is SYNTHETIC; no genuine HR record (Employee Code 2801
 * included) is read or written. Covers the leave-application-driven part of the acceptance matrix: the event matrix (which categories are Service Book events), draft / rejected / withdrawn
 * leave never creating history, exactly-once posting (retry, duplicate delivery, real concurrency), source linkage and readable narrative, immutability, cancellation, conversion, LND / Educational /
 * Sabbatical / family leave, take-on classification, timeline retrieval and historical policy binding (R1 / R2). Encashment and terminal-settlement reversals are proved in
 * LeaveEncashmentUnifiedPoolTest and TerminalLeaveP4IT; the HTTP authorization in ServiceBookGateCSecurityIT.
 */
@SpringBootTest
class LeaveServiceBookGateCIT extends LeavePolicyFixture {
    @Autowired LeaveServiceBookPostingService posting; @Autowired EmployeeServiceBookService bookService; @Autowired LegacyMigrationService legacyService;
    @Autowired LeavePolicyGovernanceService governance; @Autowired LeaveReconciliationService recon; @Autowired LeaveBalanceReconciliationRepository reconRepo;
    @Autowired LeaveAdvanceLiabilityService liabilities;

    private static final DateTimeFormatter D = DateTimeFormatter.ofPattern("dd-MM-yyyy");
    private static final LocalDate TODAY = LocalDate.now(LeavePolicyService.IST);
    private static final Map<String, Object> PURPOSE = details("purpose", "APPLIED_IN_WRITING");

    private Employee joinedOn(String prefix, LocalDate joining) { return employee(prefix, Gender.MALE, EmploymentCategory.REGULAR, joining, LocalDate.of(2005, 1, 1)); }
    private Employee eolEmployee(String prefix) { return joinedOn(prefix, BASE.minusYears(8)); }
    private int book(Long employeeId) { return count("select count(*) from employee_service_book where employee_id=?", employeeId); }
    private int leaveEntries(Long applicationId) { return count("select count(*) from employee_service_book where leave_source_id=? and leave_source_type in ('LEAVE_APPLICATION','LEAVE_APPLICATION_CANCEL')", applicationId); }
    private int entries(Long applicationId, String source, String eventType) { return count("select count(*) from employee_service_book where leave_source_id=? and leave_source_type=? and event_type=?", applicationId, source, eventType); }
    private Map<String, Object> row(Long applicationId, String source) { return jdbc.queryForMap("select * from employee_service_book where leave_source_type=? and leave_source_id=?", source, applicationId); }
    private Long sanctionedEol(Employee e, LocalDate start, int days) { Long id = create(e, "EOL", start, start.plusDays(days - 1), PURPOSE); submit(id); sanction(id); return id; }

    // ---- C01 / C02 / C23 / C28 / C29: the event matrix, from the accepted rule set ------------------------------------------------------------------

    private static final List<String> REAL_LEAVE_TYPES = List.of("CL", "EL", "HPL", "RH", "COMMUTED", "MATERNITY", "PATERNITY", "CCL", "SCL", "MISCARRIAGE", "ADOPTION", "LND", "EOL", "EDUCATIONAL", "SABBATICAL",
            "UNION", "CONTRACT_LEAVE", "CONTRACT_STATUTORY", "OUTSOURCED_LEAVE", "CASUAL_EMP_LEAVE", "MEDICAL", "COMP_CL", "LWP");

    @Test void c01_c02_theMatrix_onlyEolLndEducationalAndSabbaticalAreServiceBookEvents_everyOtherCategoryIsExplicitlyNot() {
        Set<String> flagged = new TreeSet<>(), rulesSeen = new TreeSet<>();
        jdbc.query("select t.code, bool_or(r.service_book_event) as f from leave_category_rules r join leave_types t on t.id = r.leave_type_id where r.status = 'ACTIVE' group by t.code", rs -> {
            String code = rs.getString(1); if (!REAL_LEAVE_TYPES.contains(code)) return;
            rulesSeen.add(code); if (rs.getBoolean(2)) flagged.add(code);
        });
        assertThat(flagged).as("Service Book events per the accepted JCI Leave Policy rule set (V118/V119)").containsExactlyInAnyOrder("EOL", "LND", "EDUCATIONAL", "SABBATICAL");
        // CL, RH (Leave Record Card), Maternity, Paternity, Adoption, Miscarriage, Child Care, Commuted, EL, HPL and the contractual / outsourced / casual categories are NOT Service Book events
        assertThat(rulesSeen).contains("EOL", "LND", "EDUCATIONAL", "SABBATICAL", "MATERNITY", "PATERNITY", "ADOPTION", "CCL", "CL", "HPL");
        assertThat(flagged).doesNotContain("CL", "RH", "MATERNITY", "PATERNITY", "ADOPTION", "MISCARRIAGE", "CCL", "COMMUTED", "EL", "HPL", "SCL", "COMP_CL", "CONTRACT_LEAVE", "OUTSOURCED_LEAVE", "CASUAL_EMP_LEAVE", "MEDICAL");
        // one authoritative event type per flagged category (and its own compensating type)
        assertThat(LeaveServiceBookPostingService.eventType("EOL", false)).isEqualTo("EOL_LWP");
        assertThat(LeaveServiceBookPostingService.eventType("LND", false)).isEqualTo("LEAVE_NOT_DUE");
        assertThat(LeaveServiceBookPostingService.eventType("EDUCATIONAL", false)).isEqualTo("EDUCATIONAL_LEAVE");
        assertThat(LeaveServiceBookPostingService.eventType("SABBATICAL", true)).isEqualTo("SABBATICAL_LEAVE_CANCELLED");
    }

    // ---- C03: nothing permanent before the final sanction --------------------------------------------------------------------------------------------

    @Test void c03_draftSubmittedRejectedAndWithdrawnLeaveNeverCreatePermanentHistory() {
        Employee e = eolEmployee("GCA");
        Long draft = create(e, "EOL", BASE, BASE.plusDays(9), PURPOSE);
        assertThat(book(e.getId())).as("a draft").isZero();
        submit(draft);
        assertThat(book(e.getId())).as("submitted, awaiting sanction").isZero();
        leaveService.rejectWithRemarks(draft, "not admissible", approver.getId());
        assertThat(load(draft).getStatus()).isEqualTo(LeaveApplicationStatus.REJECTED);
        assertThat(book(e.getId())).as("rejected").isZero();
        Long pending = create(e, "EOL", BASE.plusDays(100), BASE.plusDays(109), PURPOSE); submit(pending);
        leaveService.cancel(pending);                                                                   // withdrawn while still pending: it never became effective
        assertThat(load(pending).getStatus()).isEqualTo(LeaveApplicationStatus.CANCELLED);
        Long draftWithdrawn = create(e, "EOL", BASE.plusDays(200), BASE.plusDays(209), PURPOSE);
        leaveService.cancel(draftWithdrawn);
        assertThat(book(e.getId())).as("withdrawn (pending / draft): no permanent entry and no compensating entry").isZero();
    }

    // ---- C04 - C06 / C08 - C10: exactly one source-linked, readable entry; retries and duplicate delivery are idempotent ----------------------------------

    @Test void c04_to_c10_sanctionCreatesExactlyOneSourceLinkedReadableEntry_retriesAndRepeatedSanctionAreIdempotent() {
        Employee e = eolEmployee("GCB");
        Long id = create(e, "EOL", BASE, BASE.plusDays(29), PURPOSE); submit(id);
        assertThat(leaveEntries(id)).isZero();
        sanction(id);
        assertThat(entries(id, "LEAVE_APPLICATION", "EOL_LWP")).as("C04: exactly one entry at final sanction").isEqualTo(1);
        assertThat(leaveEntries(id)).isEqualTo(1);

        Map<String, Object> r = row(id, "LEAVE_APPLICATION");
        assertThat(((Number) r.get("employee_id")).longValue()).as("C09: linked to the employee (business identity resolved by the employee record)").isEqualTo(e.getId());
        assertThat(r.get("leave_source_id")).isEqualTo(id);                                              // C08: the authoritative application
        assertThat(r.get("event_date")).isEqualTo(java.sql.Date.valueOf(BASE));                          // effective / from date
        assertThat(r.get("order_number")).as("business reference LV-<application>").isEqualTo("LV-" + id);
        assertThat(r.get("is_migrated")).isEqualTo(false);
        assertThat(r.get("leave_ledger_entry_id")).as("EOL is non-debit: no ledger entry").isNull();
        assertThat(r.get("gross_amount")).as("Service Book calculates no money").isNull(); assertThat(r.get("days_encashed")).isNull(); assertThat(r.get("basic_pay")).isNull();
        assertThat(r.get("created_at")).isNotNull();
        String remarks = (String) r.get("remarks");                                                       // C10
        assertThat(remarks).contains("Extraordinary Leave sanctioned from " + D.format(BASE) + " to " + D.format(BASE.plusDays(29)) + " (30 days)")
                .contains("does not count for increment").contains("Leave application LV-" + id).contains("sanctioned by " + approver.getEmployeeCode());
        assertThat(String.valueOf(r.get("event_description"))).contains("Extraordinary Leave from " + D.format(BASE));

        // C05 / C06: a retry, a duplicate delivery of the same event, and a repeated sanction never add a second entry
        assertThat(Boolean.TRUE.equals(tx.execute(s -> posting.post(load(id), false, "retry")))).isFalse();
        assertThat(Boolean.TRUE.equals(tx.execute(s -> posting.post(load(id), false, "duplicate delivery")))).isFalse();
        assertThatThrownBy(() -> sanction(id)).isInstanceOf(BusinessRuleViolationException.class);
        assertThat(leaveEntries(id)).isEqualTo(1);
        // the trigger is the final sanction only: the entry is dated by the leave, not by the time of posting
        assertThat(load(id).getStatus()).isEqualTo(LeaveApplicationStatus.APPROVED);
    }

    // ---- C07: real concurrency ---------------------------------------------------------------------------------------------------------------------------

    @Test void c07_concurrentDeliveriesOfTheSameEventPostOnce_neverAnError() throws Exception {
        Employee e = eolEmployee("GCC");
        Long id = tx.execute(s -> {
            LeaveApplication a = new LeaveApplication(e, type("EOL"), BASE, BASE.plusDays(9), calendarDays(BASE, BASE.plusDays(9)), "history");
            a.setStatus(LeaveApplicationStatus.APPROVED); a.setWorkflowStage(LeaveWorkflowStage.SANCTIONED);
            return applications.saveAndFlush(a).getId();
        });
        assertThat(leaveEntries(id)).isZero();
        assertThat(deliver(id, false, 6)).as("exactly one of six concurrent sanction deliveries writes").isEqualTo(1);
        assertThat(entries(id, "LEAVE_APPLICATION", "EOL_LWP")).isEqualTo(1);
        assertThat(deliver(id, true, 6)).as("exactly one of six concurrent cancellation deliveries writes").isEqualTo(1);
        assertThat(entries(id, "LEAVE_APPLICATION_CANCEL", "EOL_LWP_CANCELLED")).isEqualTo(1);
        assertThat(book(e.getId())).isEqualTo(2);
    }

    private int deliver(Long id, boolean cancellation, int threads) throws Exception {
        CyclicBarrier barrier = new CyclicBarrier(threads); ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<Boolean>> results = new ArrayList<>();
            for (int i = 0; i < threads; i++) results.add(pool.submit(() -> {
                barrier.await(15, TimeUnit.SECONDS);
                return tx.execute(s -> posting.post(load(id), cancellation, "delivery"));
            }));
            int written = 0; for (Future<Boolean> f : results) if (Boolean.TRUE.equals(f.get(90, TimeUnit.SECONDS))) written++;   // any exception fails the test here
            return written;
        } finally { pool.shutdownNow(); }
    }

    // ---- C11 - C13 / C30 / C31: cancellation, immutability, timeline -----------------------------------------------------------------------------------

    @Test void c11_c12_c13_c30_c31_cancellationAddsACompensatingEntry_theOriginalStaysUntouched_repeatsAreIdempotent_timelineShowsBoth() {
        Employee e = eolEmployee("GCD");
        Long id = sanctionedEol(e, BASE, 10);
        Map<String, Object> original = row(id, "LEAVE_APPLICATION");

        leaveService.cancel(id);
        assertThat(entries(id, "LEAVE_APPLICATION_CANCEL", "EOL_LWP_CANCELLED")).as("C12: one compensating entry").isEqualTo(1);
        Map<String, Object> compensation = row(id, "LEAVE_APPLICATION_CANCEL");
        assertThat(compensation.get("event_date")).isEqualTo(java.sql.Date.valueOf(TODAY));
        assertThat((String) compensation.get("remarks")).contains("Extraordinary Leave sanctioned from " + D.format(BASE)).contains("was cancelled on " + D.format(TODAY)).contains("Leave application LV-" + id);
        assertThat(row(id, "LEAVE_APPLICATION")).as("C11: the original entry is byte-for-byte unchanged and still present").isEqualTo(original);

        assertThatThrownBy(() -> leaveService.cancel(id)).as("C13: repeated cancellation").isInstanceOf(BusinessRuleViolationException.class);
        assertThat(Boolean.TRUE.equals(tx.execute(s -> posting.post(load(id), true, "duplicate cancellation")))).isFalse();
        assertThat(leaveEntries(id)).as("one original + one compensation").isEqualTo(2);

        // C30 / C31: both entries are retrievable through both timeline paths, chronologically, with source and correction visible
        List<ServiceBookEventResponse> timeline = legacyService.getServiceBookTimeline(e.getId());
        assertThat(timeline).isEqualTo(bookService.timeline(e.getId()));
        assertThat(timeline).extracting(ServiceBookEventResponse::eventType).containsExactlyInAnyOrder("EOL_LWP", "EOL_LWP_CANCELLED");
        assertThat(timeline).as("chronological (event date, then id)").isSortedAccordingTo(Comparator.comparing(ServiceBookEventResponse::eventDate).thenComparing(ServiceBookEventResponse::id));
        assertThat(timeline).allSatisfy(ev -> { assertThat(ev.orderNumber()).isEqualTo("LV-" + id); assertThat(ev.leaveSourceId()).isEqualTo(id); assertThat(ev.remarks()).isNotBlank(); assertThat(ev.isMigrated()).isFalse(); });
        assertThat(timeline).extracting(ServiceBookEventResponse::leaveSourceType).containsExactlyInAnyOrder("LEAVE_APPLICATION", "LEAVE_APPLICATION_CANCEL");
    }

    // ---- C14: conversion --------------------------------------------------------------------------------------------------------------------------------

    @Test void c14_conversion_theOriginalEntryStays_theCorrectionNamesTheConversion_andTheNewLeaveLinksBack() {
        Employee e = eolEmployee("GCE"); balance(e, "EL", BASE.getYear(), "60");
        // (a) a Service Book leave converted to a category that is not a Service Book event
        Long eol = sanctionedEol(e, BASE, 10);
        Map<String, Object> original = row(eol, "LEAVE_APPLICATION");
        Long elTarget = type("EL").getId();
        var outcome = leaveService.convertSanctioned(eol, elTarget, details(), "medical grounds", approver, null);
        assertThat(load(eol).getStatus()).isEqualTo(LeaveApplicationStatus.CONVERTED);
        assertThat(row(eol, "LEAVE_APPLICATION")).as("the original sanction entry is not rewritten").isEqualTo(original);
        assertThat(entries(eol, "LEAVE_APPLICATION_CANCEL", "EOL_LWP_CANCELLED")).isEqualTo(1);
        assertThat((String) row(eol, "LEAVE_APPLICATION_CANCEL").get("remarks")).contains("was converted to Earned Leave on " + D.format(TODAY));
        Long converted = outcome.converted().getId();
        assertThat(load(converted).getConvertedFromApplicationId()).isEqualTo(eol);
        assertThat(leaveEntries(converted)).as("Earned Leave is not a Service Book event: no new entry").isZero();
        assertThatThrownBy(() -> leaveService.convertSanctioned(eol, elTarget, details(), "again", approver, null)).isInstanceOf(BusinessRuleViolationException.class);
        assertThat(leaveEntries(eol)).as("a repeated conversion adds nothing").isEqualTo(2);

        // (b) a leave that is not a Service Book event converted INTO one: the new leave gets its own entry, naming the leave it replaced
        Employee f = eolEmployee("GCF"); balance(f, "EL", BASE.getYear(), "60");
        Long el = create(f, "EL", BASE.plusDays(200), BASE.plusDays(204), details()); submit(el); sanction(el);
        assertThat(leaveEntries(el)).as("EL never had an entry").isZero();
        Long eolConverted = leaveService.convertSanctioned(el, type("EOL").getId(), PURPOSE, "regularisation", approver, null).converted().getId();
        assertThat(load(el).getStatus()).isEqualTo(LeaveApplicationStatus.CONVERTED);
        assertThat(leaveEntries(el)).as("the original EL was never a Service Book event: no compensating entry either").isZero();
        assertThat(entries(eolConverted, "LEAVE_APPLICATION", "EOL_LWP")).isEqualTo(1);
        assertThat((String) row(eolConverted, "LEAVE_APPLICATION").get("remarks")).contains("by conversion of LV-" + el).contains("Leave application LV-" + eolConverted);
        assertThat(load(eolConverted).getConvertedFromApplicationId()).isEqualTo(el);
    }

    // ---- C19 / C20: Leave Not Due -----------------------------------------------------------------------------------------------------------------------

    @Test void c19_c20_leaveNotDue_serviceBookEntryOnSanctionAndCompensationOnCancel_noPayrollRecoveryIsCreatedByServiceBook() {
        Employee e = young("GCG", Gender.MALE);
        Long id = create(e, "LND", BASE, BASE.plusDays(29), details("medicalGrounds", true));
        evidence(id, e, "MEDICAL_CERTIFICATE", regular("GCH", Gender.FEMALE));
        submit(id); assertThat(leaveEntries(id)).isZero();
        sanction(id);
        assertThat(entries(id, "LEAVE_APPLICATION", "LEAVE_NOT_DUE")).isEqualTo(1);
        Map<String, Object> r = row(id, "LEAVE_APPLICATION");
        assertThat((String) r.get("remarks")).contains("Leave Not Due sanctioned from " + D.format(BASE) + " to " + D.format(BASE.plusDays(29)) + " (30 days)");
        assertThat(r.get("gross_amount")).as("no recovery / monetary amount on the Service Book").isNull();
        assertThat(count("select count(*) from leave_advance_liabilities where application_id=?", id)).as("the HPL-in-advance liability is the leave engine's").isEqualTo(1);
        String recoveries = "select count(*) from leave_advance_recovery_requirements r join leave_advance_liabilities l on l.id = r.liability_id where l.application_id = ?";
        assertThat(count(recoveries, id)).as("C20: Gate C creates no payroll recovery requirement (LND recovery stays PAYROLL_INTEGRATION_PENDING at separation)").isZero();
        assertThat(count("select count(*) from leave_payroll_adjustment_requirements where employee_id=?", e.getId())).isZero();
        leaveService.cancel(id);
        assertThat(entries(id, "LEAVE_APPLICATION_CANCEL", "LEAVE_NOT_DUE_CANCELLED")).isEqualTo(1);
        assertThat(entries(id, "LEAVE_APPLICATION", "LEAVE_NOT_DUE")).as("original retained").isEqualTo(1);
        assertThat(count(recoveries, id)).as("still no recovery calculated").isZero();
    }

    // ---- C21 / C22: Educational and Sabbatical ----------------------------------------------------------------------------------------------------------

    @Test void c21_educationalLeave_entryOnSanction_compensationOnCancellation() {
        Employee e = joinedOn("GCI", BASE.minusYears(9)); Employee hr = regular("GCJ", Gender.FEMALE);
        Long id = create(e, "EDUCATIONAL", BASE, BASE.plusMonths(3).minusDays(1), details("course", "M.Tech Jute Technology", "institution", "Test Institute", "connectedWithDuties", true));
        evidence(id, e, "COURSE_ADMISSION", hr); submit(id);
        assertThat(leaveEntries(id)).isZero();
        sanction(id);
        assertThat(entries(id, "LEAVE_APPLICATION", "EDUCATIONAL_LEAVE")).isEqualTo(1);
        assertThat((String) row(id, "LEAVE_APPLICATION").get("remarks")).contains("Educational Leave sanctioned from " + D.format(BASE));
        assertThat(Boolean.TRUE.equals(tx.execute(s -> posting.post(load(id), false, "retry")))).isFalse();
        leaveService.cancel(id);
        assertThat(entries(id, "LEAVE_APPLICATION_CANCEL", "EDUCATIONAL_LEAVE_CANCELLED")).isEqualTo(1);
        assertThat(leaveEntries(id)).isEqualTo(2);
    }

    @Test void c22_sabbaticalLeave_entryOnSanction_compensationOnCancellation() {
        Employee e = employee("GCK", Gender.MALE, EmploymentCategory.REGULAR, BASE.minusYears(10), BASE.minusYears(45));
        Long id = live(e, "SABBATICAL", BASE, BASE.plusDays(364), details());
        assertThat(leaveEntries(id)).as("pending").isZero();
        sanction(id);
        assertThat(entries(id, "LEAVE_APPLICATION", "SABBATICAL_LEAVE")).isEqualTo(1);
        assertThat((String) row(id, "LEAVE_APPLICATION").get("remarks")).contains("Sabbatical Leave sanctioned from " + D.format(BASE)).contains("(365 days)");
        assertThat(Boolean.TRUE.equals(tx.execute(s -> posting.post(load(id), false, "retry")))).isFalse();
        leaveService.cancel(id);
        assertThat(entries(id, "LEAVE_APPLICATION_CANCEL", "SABBATICAL_LEAVE_CANCELLED")).isEqualTo(1);
        assertThat(leaveEntries(id)).isEqualTo(2);
    }

    // ---- C23: Maternity / Paternity / Adoption ---------------------------------------------------------------------------------------------------------

    @Test void c23_maternityPaternityAndAdoption_areNotServiceBookEvents_sanctionedAndCancelledLeaveLeavesTheServiceBookUntouched() {
        LocalDate delivery = BASE.plusDays(60);
        Employee father = regular("GCL", Gender.MALE); child(father, delivery.minusYears(4), FamilyRelationshipType.SON); Employee hr = regular("GCM", Gender.FEMALE);
        Long pat = create(father, "PATERNITY", delivery, delivery.plusDays(14), details("deliveryDate", delivery.toString())); submit(pat);
        evidence(pat, father, "BIRTH_CERTIFICATE", hr); sanction(pat);
        assertThat(load(pat).getStatus()).isEqualTo(LeaveApplicationStatus.APPROVED);

        Employee mother = regular("GCN", Gender.FEMALE);
        Long mat = create(mother, "MATERNITY", BASE, BASE.plusDays(181), details());
        evidence(mat, mother, "SPECIALIST_CERTIFICATE", hr); submit(mat); sanction(mat);
        assertThat(load(mat).getStatus()).isEqualTo(LeaveApplicationStatus.APPROVED);

        Employee adopter = regular("GCO", Gender.FEMALE);
        Long ado = create(adopter, "ADOPTION", BASE, BASE.plusDays(100), details("adoptionDate", BASE.toString(), "childDateOfBirth", BASE.minusMonths(2).toString()));
        evidence(ado, adopter, "ADOPTION_EVIDENCE", hr); submit(ado); sanction(ado);
        assertThat(load(ado).getStatus()).isEqualTo(LeaveApplicationStatus.APPROVED);

        for (Employee e : List.of(father, mother, adopter)) assertThat(book(e.getId())).as("no Service Book entry for a sanctioned family leave (accepted rule set: Leave Record Card / leave account)").isZero();
        for (Long id : List.of(pat, mat, ado)) { assertThat(load(id).getPolicySnapshot()).containsEntry("serviceBookEvent", false); leaveService.cancel(id); }
        for (Employee e : List.of(father, mother, adopter)) assertThat(book(e.getId())).as("and none for their cancellation").isZero();
    }

    // ---- C27: migration / baseline take-on --------------------------------------------------------------------------------------------------------------

    @Test void c27_migrationTakeOn_isLedgerProvenanceOnly_noServiceBookEntry_noSecondBalanceSource() {
        Employee maker = regular("GCP", Gender.MALE), checker = regular("GCQ", Gender.FEMALE), subject = regular("GCR", Gender.MALE);
        Long id = tx.execute(s -> reconRepo.saveAndFlush(new LeaveBalanceReconciliation(subject, type("EL"), 2026)).getId());
        recon.prepare(id, maker.getId());
        recon.certify(id, new BigDecimal("12.5"), checker.getId(), LocalDate.of(2026, 1, 1), "HR statement 1/2026");
        recon.activate(id, checker.getId());
        assertThat(count("select count(*) from leave_ledger_entries where employee_id=? and source='MIGRATION_OPENING_BALANCE'", subject.getId())).as("the take-on is a ledger posting (Gate A)").isEqualTo(1);
        assertThat(book(subject.getId())).as("MIGRATION_TAKE_ON_SERVICE_BOOK = NOT_REQUIRED: the physical Service Book is the EVIDENCE of the opening balance, not a target of it").isZero();
        // architectural: neither take-on path depends on the Service Book, so neither can become a second balance source through it
        for (Class<?> c : List.of(LeaveReconciliationService.class, LeaveBaselineTakeOnService.class)) {
            Set<Class<?>> deps = new java.util.HashSet<>();
            for (Field f : c.getDeclaredFields()) deps.add(f.getType());
            for (Constructor<?> k : c.getDeclaredConstructors()) deps.addAll(List.of(k.getParameterTypes()));
            assertThat(deps).as(c.getSimpleName()).doesNotContain(in.gov.jci.hrms.repository.EmployeeServiceBookRepository.class, LeaveServiceBookPostingService.class, EmployeeServiceBookService.class);
        }
        // and the Service Book never derives a leave balance: it holds no balance / ledger dependency of its own
        Set<Class<?>> postingDeps = new java.util.HashSet<>();
        for (Field f : LeaveServiceBookPostingService.class.getDeclaredFields()) postingDeps.add(f.getType());
        assertThat(postingDeps).noneMatch(t -> t.getSimpleName().contains("Balance") || t.getSimpleName().contains("Ledger") || t.getSimpleName().contains("Statutory"));
    }

    // ---- C32 / C33: policy R1 -> R2 --------------------------------------------------------------------------------------------------------------------

    @Test void c32_c33_aServiceBookEventOfPolicyVersion1IsNotChangedByVersion2_andANewEventResolvesUnderVersion2() {
        String code = "GC" + seq, key = code + ":REGULAR";
        LocalDate startV1 = LocalDate.of(2041, 4, 1), future = LocalDate.of(2041, 6, 3), afterEffective = LocalDate.of(2041, 6, 10);
        long typeId = jdbc.queryForObject("INSERT INTO leave_types (code, name, annual_quota, max_accumulation_days, is_encashable, career_limit_days, is_active) VALUES (?, ?, 0.0, NULL, false, NULL, true) RETURNING id", Long.class, code, "Gate C synthetic " + code);
        try {
            jdbc.update("INSERT INTO leave_type_cadre_eligibility (leave_type_id, employment_category) VALUES (?, 'REGULAR')", typeId);
            long v1 = jdbc.queryForObject("INSERT INTO leave_category_rules (leave_type_id, employment_category, strict_category, version, effective_from, status, min_service_months, min_spell_days, max_spell_days, annual_limit_days, career_limit_days, "
                    + "max_spells_per_year, holiday_treatment, accounting_mode, pay_consequence, service_book_event, source_clause) VALUES (?, 'REGULAR', false, 1, DATE '2000-01-01', 'ACTIVE', 12, 1, 5, 30, 300, 6, 'COUNT_ALL', 'NON_DEBIT', 'PAID', true, 'Gate C synthetic rule') RETURNING id", Long.class, typeId);
            Employee e = regular("GCS", Gender.MALE), maker = regular("GCT", Gender.MALE), checker = regular("GCU", Gender.FEMALE);

            Long t1 = create(e, code, startV1, startV1.plusDays(3), details()); submit(t1); sanction(t1);
            assertThat(load(t1).getPolicyRuleId()).isEqualTo(v1);
            String type = code + "_LEAVE";                                                                 // a category with no special name: <CODE>_LEAVE
            assertThat(entries(t1, "LEAVE_APPLICATION", type)).as("T1 under rule version 1").isEqualTo(1);
            Map<String, Object> before = row(t1, "LEAVE_APPLICATION");

            governance.approve(governance.propose(new ProposalRequest(key, Map.of("MAX_SPELL_DAYS", new BigDecimal("3")), future, "Circular revises the spell limit", "JCI/HR/CIR/2041/08"), maker.getId()).proposalRef(), checker.getId(), "approved in test");
            long v2 = jdbc.queryForObject("SELECT id FROM leave_category_rules WHERE leave_type_id = ? AND version = 2", Long.class, typeId);
            assertThat(row(t1, "LEAVE_APPLICATION")).as("C32: the historical Service Book event is untouched by the new policy version").isEqualTo(before);
            assertThat(load(t1).getPolicyRuleId()).isEqualTo(v1);

            Long t2 = create(e, code, afterEffective, afterEffective.plusDays(2), details());
            assertThat(load(t2).getPolicyRuleId()).as("C33: a new leave after the effective date resolves under version 2").isEqualTo(v2);
            assertThat(load(t2).getPolicySnapshot()).containsEntry("ruleVersion", 2).containsEntry("serviceBookEvent", true);
            submit(t2); sanction(t2);
            assertThat(entries(t2, "LEAVE_APPLICATION", type)).isEqualTo(1);

            leaveService.cancel(t1);                                                                        // T1 is corrected under the policy it was sanctioned under
            assertThat(entries(t1, "LEAVE_APPLICATION_CANCEL", type + "_CANCELLED")).isEqualTo(1);
            assertThat(row(t1, "LEAVE_APPLICATION")).isEqualTo(before);
        } finally {
            jdbc.update("UPDATE leave_category_rules SET status = 'RETIRED' WHERE leave_type_id = ?", typeId);
            jdbc.update("UPDATE leave_types SET is_active = false WHERE id = ?", typeId);
        }
    }

    // ---- C42 / C47: isolation ---------------------------------------------------------------------------------------------------------------------------------

    @Test void c42_c47_everyWriteOfThisSuiteWentToADisposableDatabase_employee2801IsNeverAFixture() {
        assertThat(jdbc.queryForObject("select current_database()", String.class)).matches("jcihrms_it_[a-z0-9_]+");
        assertThat(count("select count(*) from employee_service_book esb join employees e on e.id = esb.employee_id where e.employee_code = '2801'")).isZero();
        assertThat(count("select count(*) from employee_service_book esb join employees e on e.id = esb.employee_id where e.employee_code not like 'EMP-%' and esb.leave_source_type in ('LEAVE_APPLICATION','LEAVE_APPLICATION_CANCEL')"))
                .as("only synthetic EMP-* fixtures carry Gate C entries").isZero();
    }
}
