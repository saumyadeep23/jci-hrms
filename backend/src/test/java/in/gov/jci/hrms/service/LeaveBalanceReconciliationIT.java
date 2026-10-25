package in.gov.jci.hrms.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.LeaveBalanceReconciliationRepository;
import in.gov.jci.hrms.repository.LeaveLedgerEntryRepository;
import in.gov.jci.hrms.service.LeaveReconciliationBulkImportService.ImportResult;
import in.gov.jci.hrms.service.LeaveReconciliationBulkImportService.ImportRow;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Historical Leave balance take-on on the disposable PostgreSQL (real Flyway chain B117..V122, Hibernate validation, real constraints and triggers).
 * All employees are synthetic; no genuine employee (Employee Code 2801 included) is read or written.
 */
@SpringBootTest
class LeaveBalanceReconciliationIT extends LeavePolicyFixture {
    @Autowired LeaveReconciliationService recon; @Autowired LeaveReconciliationBulkImportService bulk; @Autowired LeaveBalanceReconciliationRepository reconRepo; @Autowired LeaveLedgerEntryRepository ledgerRepo;
    @Autowired ObjectMapper json; @Autowired LeaveInitialCreditService initial; @Autowired LeaveAccrualOrchestrator orchestrator;

    private static final LocalDate TAKE_ON = LocalDate.of(2026, 1, 1);
    private Employee maker, checker, other, subject;

    @BeforeEach void people() {
        maker = regular("RMK", Gender.MALE); checker = regular("RCK", Gender.FEMALE); other = regular("ROT", Gender.MALE); subject = regular("RSB", Gender.MALE);
    }

    // ---- helpers ---------------------------------------------------------------------------------------------------------------------------------

    private Long legacy(Employee e, String head, int year) { return tx.execute(s -> reconRepo.saveAndFlush(new LeaveBalanceReconciliation(e, type(head), year)).getId()); }
    private Long required(Employee e, String head) { Long id = legacy(e, head, 2026); recon.prepare(id, maker.getId()); return id; }
    private Long verified(Employee e, String head, String value) { Long id = required(e, head); recon.certify(id, new BigDecimal(value), checker.getId(), TAKE_ON, "HR statement 42/2026"); return id; }
    private String status(Long id) { return jdbc.queryForObject("select status from leave_balance_reconciliations where id = ?", String.class, id); }
    private int ledger(Employee e, String head, String source) { return count("select count(*) from leave_ledger_entries where employee_id = ? and leave_type_id = ? and source = ?", e.getId(), type(head).getId(), source); }
    private int audit(Long id, String action) { return count("select count(*) from leave_reconciliation_audit where reconciliation_id = ? and action = ?", id, action); }
    private ImportRow row(String code, String head, String value, String source) {
        return new ImportRow(code, head, 2026, value == null ? null : new BigDecimal(value), source, "REG-" + seq, "01-01-2010 to 31-12-2025", TAKE_ON, "DOC-" + seq);
    }

    // ---- TEST 01 / 02: UNKNOWN != ZERO ----------------------------------------------------------------------------------------------------------

    @Test void t01_unknownHistoricalBalanceStaysNull_neverZero() {
        ImportResult out = bulk.importBalances(List.of(row(subject.getEmployeeCode(), "EL", null, "LEGACY_HRMS")), maker.getId());
        assertThat(out.successCount()).isEqualTo(1);
        Long id = out.rows().get(0).reconciliationId();
        assertThat(jdbc.queryForObject("select proposed_opening_balance is null from leave_balance_reconciliations where id = ?", Boolean.class, id)).as("UNKNOWN is NULL, not 0").isTrue();
        assertThat(count("select count(*) from leave_balance_reconciliations where id = ? and proposed_opening_balance = 0", id)).isZero();
        assertThatThrownBy(() -> recon.certify(id, null, checker.getId(), TAKE_ON, "ref")).isInstanceOf(BusinessRuleViolationException.class).hasMessageContaining("UNKNOWN");
        assertThat(jdbc.queryForObject("select proposed_opening_balance is null from leave_balance_reconciliations where id = ?", Boolean.class, id)).isTrue();
        assertThat(reconRepo.findUnknownStatutoryBalances()).extracting(LeaveBalanceReconciliation::getId).contains(id);
    }

    @Test void t02_missingRequiredElHplPreventsActivation() {
        for (String head : List.of("EL", "HPL")) {
            Long id = required(subject, head);                                                      // opening balance still unknown
            assertThatThrownBy(() -> recon.activate(id, checker.getId())).isInstanceOf(BusinessRuleViolationException.class).hasMessageContaining("VERIFIED");
            assertThatThrownBy(() -> recon.certify(id, null, checker.getId(), TAKE_ON, "ref")).isInstanceOf(BusinessRuleViolationException.class);
            // even bypassing the service, the database refuses a VERIFIED record without a certified value
            assertThatThrownBy(() -> jdbc.update("update leave_balance_reconciliations set status = 'VERIFIED', verified_at = now() where id = ?", id)).hasMessageContaining("ck_leave_reconciliation_verified");
            assertThat(status(id)).isEqualTo("RECONCILIATION_REQUIRED");
            assertThat(ledger(subject, head, "MIGRATION_OPENING_BALANCE")).isZero();
        }
    }

    // ---- TEST 03..06: lifecycle -------------------------------------------------------------------------------------------------------------------

    @Test void t03_legacyToReconciliationRequired_recordsTheMaker_audited_idempotent() {
        Long id = legacy(subject, "EL", 2026);
        assertThat(status(id)).isEqualTo("LEGACY");
        recon.prepare(id, maker.getId());
        assertThat(status(id)).isEqualTo("RECONCILIATION_REQUIRED");
        assertThat(jdbc.queryForObject("select prepared_by_employee_id from leave_balance_reconciliations where id = ?", Long.class, id)).isEqualTo(maker.getId());
        assertThat(audit(id, "PREPARED")).isEqualTo(1);
        recon.prepare(id, other.getId());                                                           // already prepared: no new maker, no new audit
        assertThat(jdbc.queryForObject("select prepared_by_employee_id from leave_balance_reconciliations where id = ?", Long.class, id)).isEqualTo(maker.getId());
        assertThat(audit(id, "PREPARED")).isEqualTo(1);
    }

    @Test void t04_reconciliationRequiredToVerified_onlyThroughCertification() {
        Long id = required(subject, "EL");
        assertThatThrownBy(() -> jdbc.update("update leave_balance_reconciliations set status = 'PENDING' where id = ?", id)).as("the old vocabulary is gone").hasMessageContaining("ck_leave_reconciliation_status");
        recon.certify(id, new BigDecimal("42.5"), checker.getId(), TAKE_ON, "  HR statement 42/2026  ");
        assertThat(status(id)).isEqualTo("VERIFIED");
        assertThat(jdbc.queryForObject("select proposed_opening_balance from leave_balance_reconciliations where id = ?", BigDecimal.class, id)).isEqualByComparingTo("42.5");
        assertThat(jdbc.queryForObject("select verified_by_employee_id from leave_balance_reconciliations where id = ?", Long.class, id)).isEqualTo(checker.getId());
        assertThat(jdbc.queryForObject("select evidence_reference from leave_balance_reconciliations where id = ?", String.class, id)).isEqualTo("HR statement 42/2026");
        assertThat(count("select count(*) from leave_balance_reconciliations where id = ? and certified_at is not null and verified_at is not null", id)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select certified_value from leave_reconciliation_audit where reconciliation_id = ? and action = 'CERTIFIED'", BigDecimal.class, id)).isEqualByComparingTo("42.5");
        assertThatThrownBy(() -> recon.certify(id, new BigDecimal("1"), checker.getId(), TAKE_ON, "again")).as("already VERIFIED").isInstanceOf(BusinessRuleViolationException.class);
    }

    @Test void t05_verifiedToUnifiedActive_throughActivation() {
        Long id = verified(subject, "EL", "42.5");
        recon.activate(id, checker.getId());
        assertThat(status(id)).isEqualTo("UNIFIED_ACTIVE");
        LeaveBalance b = balanceRow(subject, "EL", 2026);
        assertThat(b.getAuthorityState()).isEqualTo(LeaveAuthorityState.UNIFIED_ACTIVE);
        assertThat(b.getCreditedDays()).isEqualByComparingTo("42.5");
        assertThat(b.getPermanentBalance()).isEqualByComparingTo("42.5");
        assertThat(count("select count(*) from leave_balance_reconciliations where id = ? and activated_at is not null and activated_by_employee_id = ? and opening_ledger_entry_id is not null", id, checker.getId())).isEqualTo(1);
        assertThat(audit(id, "ACTIVATED")).isEqualTo(1);
    }

    @Test void t06_legacyToUnifiedActive_shortcutIsRejected() {
        Long id = legacy(subject, "EL", 2026);
        assertThatThrownBy(() -> recon.activate(id, checker.getId())).isInstanceOf(BusinessRuleViolationException.class).hasMessageContaining("VERIFIED");
        assertThatThrownBy(() -> recon.certify(id, new BigDecimal("10"), checker.getId(), TAKE_ON, "ref")).isInstanceOf(BusinessRuleViolationException.class).hasMessageContaining("RECONCILIATION_REQUIRED");
        assertThat(status(id)).isEqualTo("LEGACY");
        assertThat(ledger(subject, "EL", "MIGRATION_OPENING_BALANCE")).isZero();
        assertThat(balanceRow(subject, "EL", 2026)).isNull();
        assertThatThrownBy(() -> jdbc.update("update leave_balance_reconciliations set status = 'UNIFIED_ACTIVE', activated_at = now() where id = ?", id)).as("the database refuses activation without a ledger link").hasMessageContaining("ck_leave_reconciliation");
    }

    // ---- TEST 07..10: maker-checker, values, dates --------------------------------------------------------------------------------------------------

    @Test void t07_makerCannotCertifyTheirOwnRecord_neitherPreparerNorImporter() {
        Long prepared = required(subject, "EL");
        assertThatThrownBy(() -> recon.certify(prepared, new BigDecimal("5"), maker.getId(), TAKE_ON, "ref")).isInstanceOf(BusinessRuleViolationException.class).hasMessageContaining("Maker-checker");
        assertThat(status(prepared)).isEqualTo("RECONCILIATION_REQUIRED");

        Employee imported = regular("RIM", Gender.MALE);
        Long importedId = bulk.importBalances(List.of(row(imported.getEmployeeCode(), "HPL", "5", "CERTIFIED_HR_STATEMENT")), maker.getId()).rows().get(0).reconciliationId();
        assertThatThrownBy(() -> recon.certify(importedId, new BigDecimal("5"), maker.getId(), TAKE_ON, "ref")).isInstanceOf(BusinessRuleViolationException.class).hasMessageContaining("Maker-checker");

        // a record whose maker was never recorded cannot be certified at all
        Employee unprepared = regular("RUP", Gender.MALE);
        Long inventory = tx.execute(s -> { LeaveBalanceReconciliation r = new LeaveBalanceReconciliation(unprepared, type("EL"), 2026); r.setStatus(LeaveReconciliationStatus.RECONCILIATION_REQUIRED); return reconRepo.saveAndFlush(r).getId(); });
        assertThatThrownBy(() -> recon.certify(inventory, new BigDecimal("5"), checker.getId(), TAKE_ON, "ref")).isInstanceOf(BusinessRuleViolationException.class).hasMessageContaining("Maker not recorded");
        recon.prepare(inventory, maker.getId());                                                    // the maker takes ownership, then an independent checker certifies
        assertThat(recon.certify(inventory, new BigDecimal("5"), checker.getId(), TAKE_ON, "ref").getStatus()).isEqualTo(LeaveReconciliationStatus.VERIFIED);

        // and the database enforces the separation itself
        Long raw = required(regular("RDB", Gender.MALE), "EL");
        assertThatThrownBy(() -> jdbc.update("update leave_balance_reconciliations set status = 'VERIFIED', verified_at = now(), certified_at = now(), take_on_as_of_date = DATE '2026-01-01', proposed_opening_balance = 3, "
                + "verified_by_employee_id = prepared_by_employee_id where id = ?", raw)).hasMessageContaining("ck_leave_reconciliation_maker_checker");
    }

    @Test void t08_anIndependentCheckerCanCertify() {
        Long id = required(subject, "HPL");
        LeaveBalanceReconciliation certified = recon.certify(id, new BigDecimal("18"), other.getId(), TAKE_ON, "HR statement");
        assertThat(certified.getStatus()).isEqualTo(LeaveReconciliationStatus.VERIFIED);
        assertThat(jdbc.queryForObject("select verified_by_employee_id from leave_balance_reconciliations where id = ?", Long.class, id)).isEqualTo(other.getId());
    }

    @Test void t09_certificationRequiresAnExplicitValue_zeroIsAValueButUnknownIsNot() {
        Long id = required(subject, "EL");
        assertThatThrownBy(() -> recon.certify(id, null, checker.getId(), TAKE_ON, "ref")).isInstanceOf(BusinessRuleViolationException.class);
        assertThatThrownBy(() -> recon.certify(id, new BigDecimal("-1"), checker.getId(), TAKE_ON, "ref")).isInstanceOf(BusinessRuleViolationException.class);
        assertThatThrownBy(() -> recon.certify(id, new BigDecimal("5"), checker.getId(), TAKE_ON, " ")).isInstanceOf(BusinessRuleViolationException.class).hasMessageContaining("Evidence");
        assertThatThrownBy(() -> recon.certify(id, new BigDecimal("5"), checker.getId(), TAKE_ON, null)).isInstanceOf(BusinessRuleViolationException.class);
        assertThat(status(id)).isEqualTo("RECONCILIATION_REQUIRED");
        // an explicit, evidenced ZERO is a legitimate certified balance (HR states the employee has none) - and activates cleanly
        recon.certify(id, BigDecimal.ZERO, checker.getId(), TAKE_ON, "HR statement: nil balance");
        recon.activate(id, checker.getId());
        assertThat(balanceRow(subject, "EL", 2026).getPermanentBalance()).isEqualByComparingTo("0");
        assertThat(ledger(subject, "EL", "MIGRATION_OPENING_BALANCE")).isEqualTo(1);
    }

    @Test void t10_takeOnAsOfDate_isMandatory_validated_andPreservedExactly() {
        Long id = required(subject, "EL");
        assertThatThrownBy(() -> recon.certify(id, new BigDecimal("5"), checker.getId(), null, "ref")).isInstanceOf(BusinessRuleViolationException.class).hasMessageContaining("TAKE_ON_AS_OF_DATE");
        assertThatThrownBy(() -> recon.certify(id, new BigDecimal("5"), checker.getId(), LocalDate.now().plusDays(1), "ref")).isInstanceOf(BusinessRuleViolationException.class).hasMessageContaining("future");
        assertThatThrownBy(() -> recon.certify(id, new BigDecimal("5"), checker.getId(), LocalDate.of(2025, 12, 31), "ref")).isInstanceOf(BusinessRuleViolationException.class).hasMessageContaining("2026");
        assertThatThrownBy(() -> jdbc.update("update leave_balance_reconciliations set certified_at = now() where id = ?", id)).as("database: a certification always carries the take-on date").hasMessageContaining("ck_leave_reconciliation");
        LocalDate exact = LocalDate.of(2026, 3, 31);
        recon.certify(id, new BigDecimal("5"), checker.getId(), exact, "ref");
        recon.activate(id, checker.getId());
        assertThat(jdbc.queryForObject("select take_on_as_of_date from leave_balance_reconciliations where id = ?", java.sql.Date.class, id).toLocalDate()).isEqualTo(exact);
        assertThat(jdbc.queryForObject("select entry_date from leave_ledger_entries where employee_id = ? and source = 'MIGRATION_OPENING_BALANCE'", java.sql.Date.class, subject.getId()).toLocalDate()).as("the ledger is dated at the take-on date").isEqualTo(exact);
    }

    // ---- TEST 11..14: activation ------------------------------------------------------------------------------------------------------------------

    @Test void t11_activationPostsTheTakeOnExactlyOnce() {
        Long id = verified(subject, "EL", "42.5");
        recon.activate(id, checker.getId());
        assertThat(ledger(subject, "EL", "MIGRATION_OPENING_BALANCE")).isEqualTo(1);
        var entry = jdbc.queryForMap("select delta_days, pre_balance, post_balance, entry_date, transaction_category, actor_kind, actor_employee_id from leave_ledger_entries where employee_id = ? and source = 'MIGRATION_OPENING_BALANCE'", subject.getId());
        assertThat((BigDecimal) entry.get("delta_days")).isEqualByComparingTo("42.5");
        assertThat((BigDecimal) entry.get("pre_balance")).isEqualByComparingTo("0");
        assertThat((BigDecimal) entry.get("post_balance")).isEqualByComparingTo("42.5");
        assertThat(entry.get("transaction_category")).isEqualTo("MIGRATION_OPENING_BALANCE");
        assertThat(entry.get("actor_kind")).isEqualTo("EMPLOYEE");
        assertThat(((Number) entry.get("actor_employee_id")).longValue()).isEqualTo(checker.getId());
        assertThat(count("select count(*) from leave_ledger_entries where employee_id = ?", subject.getId())).as("no other posting: no invented history").isEqualTo(1);
    }

    @Test void activationAdoptsMatchingBaselineTakeOn_insteadOfPostingTheOpeningTwice() {
        LeaveLedgerEntry baseline = new LeaveLedgerEntry(subject, type("EL"), TAKE_ON, new BigDecimal("42.5"),
                "Baseline take-on verified against the service book", LeaveLedgerSource.BASELINE_TAKEON);
        baseline = ledgerRepo.saveAndFlush(baseline);

        Long id = verified(subject, "EL", "42.5");
        recon.activate(id, checker.getId());

        assertThat(ledger(subject, "EL", "BASELINE_TAKEON")).isEqualTo(1);
        assertThat(ledger(subject, "EL", "MIGRATION_OPENING_BALANCE")).isZero();
        assertThat(jdbc.queryForObject("select opening_ledger_entry_id from leave_balance_reconciliations where id = ?", Long.class, id))
                .isEqualTo(baseline.getId());
        assertThat(balanceRow(subject, "EL", 2026).getPermanentBalance()).isEqualByComparingTo("42.5");
    }

    @Test void t12_activationRetryIsIdempotent() {
        Long id = verified(subject, "EL", "42.5");
        recon.activate(id, checker.getId());
        Long first = jdbc.queryForObject("select opening_ledger_entry_id from leave_balance_reconciliations where id = ?", Long.class, id);
        LeaveBalanceReconciliation again = recon.activate(id, other.getId());                        // even a different activator only gets the existing result
        assertThat(again.getStatus()).isEqualTo(LeaveReconciliationStatus.UNIFIED_ACTIVE);
        assertThat(jdbc.queryForObject("select opening_ledger_entry_id from leave_balance_reconciliations where id = ?", Long.class, id)).isEqualTo(first);
        assertThat(ledger(subject, "EL", "MIGRATION_OPENING_BALANCE")).isEqualTo(1);
        assertThat(audit(id, "ACTIVATED")).isEqualTo(1);
        assertThat(jdbc.queryForObject("select activated_by_employee_id from leave_balance_reconciliations where id = ?", Long.class, id)).as("the first activator is kept").isEqualTo(checker.getId());
        assertThat(balanceRow(subject, "EL", 2026).getCreditedDays()).isEqualByComparingTo("42.5");
    }

    @Test void t13_concurrentActivation_singleLogicalPosting() throws Exception {
        Long id = verified(subject, "EL", "42.5");
        ExecutorService pool = Executors.newFixedThreadPool(4);
        List<Callable<String>> calls = new ArrayList<>();
        for (int i = 0; i < 4; i++) calls.add(() -> recon.activate(id, checker.getId()).getStatus().name());
        for (Future<String> f : pool.invokeAll(calls)) assertThat(f.get()).isEqualTo("UNIFIED_ACTIVE");
        pool.shutdown();
        assertThat(ledger(subject, "EL", "MIGRATION_OPENING_BALANCE")).isEqualTo(1);
        assertThat(audit(id, "ACTIVATED")).isEqualTo(1);
        assertThat(balanceRow(subject, "EL", 2026).getCreditedDays()).as("credited once, not four times").isEqualByComparingTo("42.5");
    }

    @Test void t14_takeOnLedgerProvenance_isImmutable_andLinkedToTheReconciliation() {
        Long id = verified(subject, "HPL", "18");
        recon.activate(id, checker.getId());
        Long entry = jdbc.queryForObject("select id from leave_ledger_entries where employee_id = ? and source = 'MIGRATION_OPENING_BALANCE'", Long.class, subject.getId());
        assertThat(jdbc.queryForObject("select opening_ledger_entry_id from leave_balance_reconciliations where id = ?", Long.class, id)).isEqualTo(entry);
        assertThat(jdbc.queryForObject("select sanction_reference from leave_ledger_entries where id = ?", String.class, entry)).isEqualTo("LEAVE_RECONCILIATION#" + id);
        assertThat(jdbc.queryForObject("select approver_employee_id from leave_ledger_entries where id = ?", Long.class, entry)).as("the certifier is the approver of record").isEqualTo(checker.getId());
        assertThatThrownBy(() -> jdbc.update("update leave_ledger_entries set delta_days = 999 where id = ?", entry)).hasMessageContaining("immutable");
        assertThatThrownBy(() -> jdbc.update("delete from leave_ledger_entries where id = ?", entry)).hasMessageContaining("immutable");
        assertThatThrownBy(() -> jdbc.update("update leave_reconciliation_audit set reason = 'edited' where reconciliation_id = ?", id)).hasMessageContaining("AUDIT_IMMUTABLE");
        assertThatThrownBy(() -> jdbc.update("delete from leave_reconciliation_audit where reconciliation_id = ?", id)).hasMessageContaining("AUDIT_IMMUTABLE");
        assertThatThrownBy(() -> jdbc.update("update leave_balance_reconciliations set opening_ledger_entry_id = null where id = ?", id)).as("an activated record cannot lose its ledger link").hasMessageContaining("ck_leave_reconciliation_activation");
    }

    @Test void activationRefusesToDoubleCountAnAlreadyUnifiedOrUsedProjection() {
        Long id = verified(subject, "EL", "42.5");
        LeaveBalance used = new LeaveBalance(subject, type("EL"), 2026, new BigDecimal("10"));
        used.setUsedDays(new BigDecimal("2"));
        tx.executeWithoutResult(s -> balances.saveAndFlush(used));
        assertThatThrownBy(() -> recon.activate(id, checker.getId())).isInstanceOf(BusinessRuleViolationException.class).hasMessageContaining("usage");
        assertThat(ledger(subject, "EL", "MIGRATION_OPENING_BALANCE")).isZero();

        Employee already = regular("RAU", Gender.MALE);
        Long id2 = verified(already, "EL", "5");
        LeaveBalance unified = new LeaveBalance(already, type("EL"), 2026, new BigDecimal("7.5")); unified.setAuthorityState(LeaveAuthorityState.UNIFIED_ACTIVE);
        tx.executeWithoutResult(s -> balances.saveAndFlush(unified));
        assertThatThrownBy(() -> recon.activate(id2, checker.getId())).isInstanceOf(BusinessRuleViolationException.class).hasMessageContaining("double-count");
        assertThat(status(id2)).isEqualTo("VERIFIED");
    }

    // ---- TEST 15..19: bulk import -----------------------------------------------------------------------------------------------------------------

    @Test void t15_blankBulkValueIsUnknown_notZero() throws Exception {
        String body = "{\"employeeCode\":\"" + subject.getEmployeeCode() + "\",\"leaveType\":\"EL\",\"balanceYear\":2026,\"balanceValue\":\"\",\"sourceType\":\"MANUAL_LEAVE_CARD\",\"sourceReference\":\"CARD-1\","
                + "\"sourcePeriod\":null,\"takeOnAsOfDate\":null,\"sourceDocumentRef\":null}";
        ImportRow parsed = json.readValue(body, ImportRow.class);
        assertThat(parsed.balanceValue()).as("a blank cell is UNKNOWN, not 0").isNull();
        Long id = bulk.importBalances(List.of(parsed), maker.getId()).rows().get(0).reconciliationId();
        assertThat(jdbc.queryForObject("select proposed_opening_balance is null from leave_balance_reconciliations where id = ?", Boolean.class, id)).isTrue();
        assertThat(jdbc.queryForObject("select reason from leave_reconciliation_audit where reconciliation_id = ? and action = 'IMPORTED'", String.class, id)).contains("UNKNOWN");
    }

    @Test void t16_duplicateRowsWithinOneImportAreDetected() {
        ImportResult out = bulk.importBalances(List.of(row(subject.getEmployeeCode(), "EL", "5", "LEGACY_HRMS"), row(subject.getEmployeeCode(), "EL", "9", "LEGACY_HRMS"), row(subject.getEmployeeCode(), "HPL", "3", "LEGACY_HRMS")), maker.getId());
        assertThat(out.rows()).extracting(r -> r.status()).containsExactly("SUCCESS", "DUPLICATE", "SUCCESS");
        assertThat(out.duplicateCount()).isEqualTo(1);
        assertThat(count("select count(*) from leave_balance_reconciliations where employee_id = ?", subject.getId())).isEqualTo(2);
        assertThat(jdbc.queryForObject("select proposed_opening_balance from leave_balance_reconciliations where employee_id = ? and leave_type_id = ?", BigDecimal.class, subject.getId(), type("EL").getId())).as("first row wins").isEqualByComparingTo("5");
    }

    @Test void t17_previewPersistsNothing() {
        int before = count("select count(*) from leave_balance_reconciliations");
        int auditBefore = count("select count(*) from leave_reconciliation_audit");
        ImportResult out = bulk.preview(List.of(row(subject.getEmployeeCode(), "EL", "5", "LEGACY_HRMS"), row(subject.getEmployeeCode(), "HPL", null, "LEGACY_HRMS"), row("NO-SUCH-CODE", "EL", "5", "LEGACY_HRMS")));
        assertThat(out.rows()).extracting(r -> r.status()).containsExactly("SUCCESS", "SUCCESS", "ERROR");
        assertThat(out.rows()).allSatisfy(r -> assertThat(r.reconciliationId()).isNull());
        assertThat(count("select count(*) from leave_balance_reconciliations")).isEqualTo(before);
        assertThat(count("select count(*) from leave_reconciliation_audit")).isEqualTo(auditBefore);
        assertThat(count("select count(*) from leave_balance_reconciliations where employee_id = ?", subject.getId())).isZero();
        // once imported, the same preview reports the existing records instead of proposing duplicates
        bulk.importBalances(List.of(row(subject.getEmployeeCode(), "EL", "5", "LEGACY_HRMS")), maker.getId());
        assertThat(bulk.preview(List.of(row(subject.getEmployeeCode(), "EL", "5", "LEGACY_HRMS"))).rows().get(0).status()).isEqualTo("SKIPPED");
    }

    @Test void t18_invalidRowsGiveRowLevelErrors_withoutCorruptingTheValidOnes() {
        ImportResult out = bulk.importBalances(List.of(
                row(subject.getEmployeeCode(), "EL", "5", "NOT_A_SOURCE"),
                row(subject.getEmployeeCode(), "EL", "-3", "LEGACY_HRMS"),
                row(subject.getEmployeeCode(), "CL", "3", "LEGACY_HRMS"),
                row(subject.getEmployeeCode(), "EL", "5.123456", "LEGACY_HRMS"),
                row("", "EL", "5", "LEGACY_HRMS"),
                new ImportRow(subject.getEmployeeCode(), "EL", 2026, new BigDecimal("5"), "LEGACY_HRMS", "x".repeat(300), null, TAKE_ON, null),
                new ImportRow(subject.getEmployeeCode(), "EL", 2026, new BigDecimal("5"), "LEGACY_HRMS", "REG", null, LocalDate.now().plusDays(3), null),
                row(other.getEmployeeCode(), "HPL", "11", "SERVICE_BOOK")), maker.getId());
        assertThat(out.rows()).extracting(r -> r.status()).containsExactly("ERROR", "ERROR", "ERROR", "ERROR", "ERROR", "ERROR", "ERROR", "SUCCESS");
        assertThat(out.rows().get(0).message()).contains("source type");
        assertThat(out.rows().get(1).message()).contains("negative");
        assertThat(out.rows().get(2).message()).contains("EL and HPL");
        assertThat(out.errorCount()).isEqualTo(7);
        assertThat(count("select count(*) from leave_balance_reconciliations where employee_id = ?", subject.getId())).isZero();
        assertThat(jdbc.queryForObject("select proposed_opening_balance from leave_balance_reconciliations where employee_id = ?", BigDecimal.class, other.getId())).isEqualByComparingTo("11");
        assertThat(out.rows().get(7).reconciliationId()).isNotNull();
    }

    @Test void t19_importRetryIsIdempotent_andNeverCertifiesOrActivates() {
        List<ImportRow> file = List.of(row(subject.getEmployeeCode(), "EL", "5", "CERTIFIED_HR_STATEMENT"), row(subject.getEmployeeCode(), "HPL", "8", "CERTIFIED_HR_STATEMENT"));
        assertThat(bulk.importBalances(file, maker.getId()).successCount()).isEqualTo(2);
        ImportResult retry = bulk.importBalances(file, maker.getId());
        assertThat(retry.successCount()).isZero();
        assertThat(retry.skippedCount()).isEqualTo(2);
        assertThat(count("select count(*) from leave_balance_reconciliations where employee_id = ?", subject.getId())).isEqualTo(2);
        assertThat(count("select count(*) from leave_balance_reconciliations r join leave_reconciliation_audit a on a.reconciliation_id = r.id where r.employee_id = ? and a.action = 'IMPORTED'", subject.getId())).isEqualTo(2);
        assertThat(count("select count(*) from leave_balance_reconciliations where employee_id = ? and status = 'RECONCILIATION_REQUIRED' and certified_at is null and activated_at is null and opening_ledger_entry_id is null", subject.getId())).isEqualTo(2);
        assertThat(ledger(subject, "EL", "MIGRATION_OPENING_BALANCE") + ledger(subject, "HPL", "MIGRATION_OPENING_BALANCE")).isZero();
        assertThat(balanceRow(subject, "EL", 2026)).as("importing never touches the operational balance").isNull();
    }

    // ---- TEST 20: rejection / correction ----------------------------------------------------------------------------------------------------------

    @Test void t20_rejectedThenCorrected_isFullyAudited() {
        Long id = required(subject, "EL");
        recon.certify(id, new BigDecimal("10"), checker.getId(), TAKE_ON, "first statement");
        assertThatThrownBy(() -> recon.returnForCorrection(id, checker.getId(), " ")).isInstanceOf(BusinessRuleViolationException.class).hasMessageContaining("reason");
        recon.returnForCorrection(id, checker.getId(), "statement total does not match the leave card");
        assertThat(status(id)).isEqualTo("RECONCILIATION_REQUIRED");
        assertThat(count("select count(*) from leave_balance_reconciliations where id = ? and verified_at is null and verified_by_employee_id is null and certified_at is null", id)).as("certification cleared").isEqualTo(1);
        assertThatThrownBy(() -> recon.returnForCorrection(id, checker.getId(), "again")).as("only a VERIFIED record can be returned").isInstanceOf(BusinessRuleViolationException.class);
        assertThatThrownBy(() -> recon.activate(id, checker.getId())).isInstanceOf(BusinessRuleViolationException.class);

        recon.certify(id, new BigDecimal("12"), other.getId(), TAKE_ON, "corrected statement");       // a different independent checker this time
        assertThat(status(id)).isEqualTo("VERIFIED");
        List<String> trail = jdbc.queryForList("select action from leave_reconciliation_audit where reconciliation_id = ? order by id", String.class, id);
        assertThat(trail).containsExactly("PREPARED", "CERTIFIED", "RETURNED_FOR_CORRECTION", "CERTIFIED");
        assertThat(jdbc.queryForList("select certified_value from leave_reconciliation_audit where reconciliation_id = ? and action = 'CERTIFIED' order by id", BigDecimal.class, id)).usingElementComparator(BigDecimal::compareTo).containsExactly(new BigDecimal("10"), new BigDecimal("12"));
        assertThat(jdbc.queryForObject("select reason from leave_reconciliation_audit where reconciliation_id = ? and action = 'RETURNED_FOR_CORRECTION'", String.class, id)).contains("does not match");
        assertThat(jdbc.queryForObject("select actor_employee_id from leave_reconciliation_audit where reconciliation_id = ? and action = 'RETURNED_FOR_CORRECTION'", Long.class, id)).isEqualTo(checker.getId());
        recon.activate(id, other.getId());
        assertThat(balanceRow(subject, "EL", 2026).getCreditedDays()).as("only the corrected value is posted").isEqualByComparingTo("12");
        assertThat(ledger(subject, "EL", "MIGRATION_OPENING_BALANCE")).isEqualTo(1);
    }

    // ---- TEST 21..23: interaction with the accepted V121 engine -------------------------------------------------------------------------------------

    @Test void t21_clAndRhStayCalendarYearLeaveCard_notReconciled_noCarryForward() {
        for (String head : List.of("CL", "RH")) {
            Long id = legacy(subject, head, 2026);
            assertThatThrownBy(() -> recon.prepare(id, maker.getId())).isInstanceOf(BusinessRuleViolationException.class).hasMessageContaining("Leave Card");
            assertThatThrownBy(() -> recon.certify(id, new BigDecimal("3"), checker.getId(), TAKE_ON, "ref")).isInstanceOf(BusinessRuleViolationException.class);
            assertThat(status(id)).isEqualTo("LEGACY");
            assertThat(ledger(subject, head, "MIGRATION_OPENING_BALANCE")).isZero();
        }
        LeaveBalance cl = new LeaveBalance(subject, type("CL"), 2026, new BigDecimal("8"));
        tx.executeWithoutResult(s -> balances.saveAndFlush(cl));
        Long el = verified(subject, "EL", "20");
        recon.activate(el, checker.getId());
        assertThat(balanceRow(subject, "CL", 2026).getCreditedDays()).as("an EL take-on never touches the Leave Card").isEqualByComparingTo("8");
        assertThat(balanceRow(subject, "CL", 2026).getAuthorityState()).isEqualTo(LeaveAuthorityState.LEGACY);
        assertThat(bulk.importBalances(List.of(row(other.getEmployeeCode(), "RH", "2", "LEGACY_HRMS")), maker.getId()).rows().get(0).message()).contains("Leave Card");
    }

    @Test void t22_certifiedTakeOnIsTheBasisOfTheNextV121Accrual_noDoubleCounting() {
        Employee migrated = regular("RMG", Gender.MALE);
        LeaveBalance legacyEl = new LeaveBalance(migrated, type("EL"), 2026, new BigDecimal("40"));      // unverified legacy projection: not authoritative, not credited on
        tx.executeWithoutResult(s -> balances.saveAndFlush(legacyEl));
        Long el = verified(migrated, "EL", "20"), hpl = verified(migrated, "HPL", "12");
        LeaveAccrualOrchestrator.RunSummary beforeTakeOn = orchestrator.runDue(LocalDate.of(2027, 1, 1), "SCHEDULER", "test");
        assertThat(count("select count(*) from leave_credit_postings p join leave_types t on t.id = p.leave_type_id where p.employee_id = ? and t.code in ('EL','HPL')", migrated.getId())).as("nothing is credited before activation (" + beforeTakeOn + ")").isZero();

        recon.activate(el, checker.getId()); recon.activate(hpl, checker.getId());
        assertThat(balanceRow(migrated, "EL", 2026).getPermanentBalance()).as("certified 20 replaces the unverified 40").isEqualByComparingTo("20");
        assertThat(jdbc.queryForObject("select delta_days from leave_ledger_entries where employee_id = ? and source = 'MIGRATION_OPENING_BALANCE' and leave_type_id = ?", BigDecimal.class, migrated.getId(), type("EL").getId())).isEqualByComparingTo("-20");
        assertThat(jdbc.queryForObject("select pre_balance from leave_ledger_entries where employee_id = ? and source = 'MIGRATION_OPENING_BALANCE' and leave_type_id = ?", BigDecimal.class, migrated.getId(), type("EL").getId())).as("the replaced projection is on the record").isEqualByComparingTo("40");

        LeaveAccrualOrchestrator.RunSummary jan = orchestrator.runDue(LocalDate.of(2027, 1, 1), "SCHEDULER", "test");
        assertThat(jan.failed()).as(jan.exceptions().toString()).isZero();
        assertThat(balanceRow(migrated, "EL", 2027).getPermanentBalance()).as("20 carried + 15 credited, nothing counted twice").isEqualByComparingTo("35");
        assertThat(balanceRow(migrated, "HPL", 2027).getPermanentBalance()).as("12 carried + 10 credited").isEqualByComparingTo("22");
        assertThat(jdbc.queryForObject("select credit_days from leave_credit_postings p join leave_types t on t.id = p.leave_type_id where p.employee_id = ? and t.code = 'EL' and p.period_key = 'JAN_JUN_2027'", BigDecimal.class, migrated.getId())).isEqualByComparingTo("15");
        orchestrator.runDue(LocalDate.of(2027, 1, 1), "SCHEDULER", "test");                                // the scheduler fires twice
        assertThat(balanceRow(migrated, "EL", 2027).getPermanentBalance()).isEqualByComparingTo("35");
        assertThat(ledger(migrated, "EL", "MIGRATION_OPENING_BALANCE")).isEqualTo(1);
    }

    @Test void t23_migratedEmployeeNeverReceivesInitialJoiningCredit() {
        Employee migrated = regular("RNJ", Gender.MALE);                                                   // written directly with an old DOJ: no onboarding event, no outbox request
        Long el = verified(migrated, "EL", "20"), hpl = verified(migrated, "HPL", "12");
        recon.activate(el, checker.getId()); recon.activate(hpl, checker.getId());
        assertThat(initial.activate(migrated.getId(), LocalDate.of(2026, 9, 21), "HR_RETRY", "hr").status()).isEqualTo("NO_REQUEST");
        orchestrator.runDue(LocalDate.of(2027, 1, 1), "SCHEDULER", "test");
        assertThat(count("select count(*) from leave_ledger_entries where employee_id = ? and source = 'INITIAL_JOINING_CREDIT'", migrated.getId())).isZero();
        assertThat(count("select count(*) from leave_credit_postings where employee_id = ? and event_type = 'INITIAL_JOINING_CREDIT'", migrated.getId())).isZero();
        assertThat(count("select count(*) from leave_initialization_requests where employee_id = ?", migrated.getId())).isZero();
        assertThat(count("select count(*) from leave_ledger_entries where employee_id = ? and source = 'MIGRATION_OPENING_BALANCE'", migrated.getId())).isEqualTo(2);
    }
}
