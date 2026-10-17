package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.InsufficientLeaveBalanceException;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.access.AccessDeniedException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Leave Conversion (Policy 14): 30-day window, original authority from the immutable route snapshot, target revalidation, compensating immutable accounting, Payroll adjustment requirement, duplicates and concurrency. */
@SpringBootTest
class LeaveConversionIT extends LeavePolicyFixture {
    @Autowired LeaveConversionService conversions; @Autowired StatutoryLeaveLedgerService statutory;
    private static final LocalDate TODAY = LocalDate.now(LeavePolicyService.IST);

    private Employee authority;

    /** The ORIGINAL sanctioning authority as recorded in the immutable route snapshot of the application (a different person from the fixture's route mock). */
    private void routeStep(Long applicationId) {
        if (authority == null) authority = regular("CVA", Gender.FEMALE);
        Long ruleId = jdbc.queryForObject("insert into leave_sanction_rules (rule_code, description, office_category, authority_resolver_type, sanction_functional_role_id, authority_scope_mode, priority, effective_from, "
                + "source_type, source_reference, source_date, version) select ?, 'conversion test', 'HEAD_OFFICE', 'FIXED_FUNCTIONAL_ROLE', role_id, 'GLOBAL', 1, date '2000-01-01', 'TEST', 'test', date '2000-01-01', 1 "
                + "from functional_role_master where role_code = 'MANAGING_DIRECTOR' returning id", Long.class, "CVT-" + seq + "-" + applicationId);
        jdbc.update("insert into leave_application_route_steps (leave_application_id, sequence_no, authority_employee_id, step_type, rule_id, rule_version, source_reference) values (?, 1, ?, 'SANCTIONING_AUTHORITY', ?, 1, 'test')",
                applicationId, authority.getId(), ruleId);
    }

    /** A sanctioned leave ending on {@code end} (3 days), with its route snapshot. Sanction is by the fixture's route mock; the recorded authority is {@code authority}. */
    private Long sanctioned(Employee e, String code, LocalDate end) {
        Long id = create(e, code, end.minusDays(2), end, details());
        submit(id); sanction(id); routeStep(id);
        return id;
    }

    private void legacyBalances(Employee e, int year) { balance(e, "EL", year, "30"); balance(e, "HPL", year, "30"); balance(e, "CL", year, "8"); }

    private String status(Long id) { return jdbc.queryForObject("select status from leave_applications where id = ?", String.class, id); }
    private Long targetId(String code) { return type(code).getId(); }

    // ---- window ----------------------------------------------------------------------------------------------------------------------------------

    @Test void day30AfterJoiningDuty_isAccepted_day31_isHardBlocked_beforeReturn_isBlocked() {
        Employee e = regular("CW1", Gender.MALE); legacyBalances(e, TODAY.getYear());
        Long day30 = sanctioned(e, "EL", TODAY.minusDays(31));                                    // return date = today - 30
        assertThat(conversions.request(e.getId(), day30, targetId("HPL"), "converted", null, null).status()).isEqualTo("PENDING");
        Employee f = regular("CW2", Gender.MALE); legacyBalances(f, TODAY.getYear());
        Long day31 = sanctioned(f, "EL", TODAY.minusDays(32));                                    // return date = today - 31
        assertThatThrownBy(() -> conversions.request(f.getId(), day31, targetId("HPL"), "late", null, null)).hasMessageStartingWith("CONVERSION_WINDOW_EXPIRED:");
        Employee g = regular("CW3", Gender.MALE); legacyBalances(g, TODAY.getYear());
        Long notReturned = sanctioned(g, "EL", TODAY.plusDays(5));
        assertThatThrownBy(() -> conversions.request(g.getId(), notReturned, targetId("HPL"), "early", null, null)).hasMessageStartingWith("CONVERSION_BEFORE_RETURN:");
        // the actual resumption date, when recorded, is the return date
        Employee h = regular("CW4", Gender.MALE); legacyBalances(h, TODAY.getYear());
        Long resumed = sanctioned(h, "EL", TODAY.minusDays(40));
        jdbc.update("update leave_applications set actual_resumption_date = ? where id = ?", java.sql.Date.valueOf(TODAY.minusDays(30)), resumed);
        assertThat(conversions.request(h.getId(), resumed, targetId("HPL"), "resumption based", null, null).returnDate()).isEqualTo(TODAY.minusDays(30));
    }

    @Test void theOriginalMustExist_beSanctioned_belongToTheRequester_andTheTargetMustDiffer() {
        Employee e = regular("CO1", Gender.MALE), other = regular("CO2", Gender.MALE); legacyBalances(e, TODAY.getYear());
        assertThatThrownBy(() -> conversions.request(e.getId(), 987654321L, targetId("HPL"), "x", null, null)).hasMessageStartingWith("CONVERSION_ORIGINAL_NOT_FOUND:");
        Long draft = create(e, "EL", TODAY.minusDays(20), TODAY.minusDays(18), details());
        assertThatThrownBy(() -> conversions.request(e.getId(), draft, targetId("HPL"), "x", null, null)).hasMessageStartingWith("CONVERSION_NOT_ELIGIBLE:");
        Long ok = sanctioned(e, "EL", TODAY.minusDays(5));
        assertThatThrownBy(() -> conversions.request(other.getId(), ok, targetId("HPL"), "not mine", null, null)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> conversions.request(e.getId(), ok, targetId("EL"), "same", null, null)).hasMessageStartingWith("CONVERSION_SAME_CATEGORY:");
        assertThatThrownBy(() -> conversions.request(e.getId(), ok, targetId("HPL"), " ", null, null)).hasMessageStartingWith("REASON_REQUIRED:");
        assertThatThrownBy(() -> conversions.request(e.getId(), ok, targetId("RH"), "rh", null, null)).hasMessageStartingWith("CONVERSION_TARGET_NOT_SUPPORTED:");
        assertThatThrownBy(() -> conversions.get(conversions.request(e.getId(), ok, targetId("HPL"), "mine", null, null).id(), other.getId())).isInstanceOf(AccessDeniedException.class);
    }

    // ---- authority: the ORIGINAL route snapshot --------------------------------------------------------------------------------------------------

    @Test void routedToTheOriginalSanctioningAuthority_neverRecalculated_onlyThatAuthorityMayDecide_applicantCannot() {
        Employee e = regular("CR1", Gender.MALE); legacyBalances(e, TODAY.getYear());
        Long orig = sanctioned(e, "EL", TODAY.minusDays(5));
        Mockito.clearInvocations(routeMock);
        var view = conversions.request(e.getId(), orig, targetId("HPL"), "converted", null, null);
        assertThat(jdbc.queryForObject("select assigned_to_employee_id from leave_conversion_requests where id = ?", Long.class, view.id())).isEqualTo(authority.getId());
        assertThat(jdbc.queryForObject("select authority_employee_id from leave_application_route_steps where id = (select route_step_id from leave_conversion_requests where id = ?)", Long.class, view.id())).isEqualTo(authority.getId());
        assertThatThrownBy(() -> conversions.approve(view.id(), approver.getId(), null)).as("the CURRENT resolver's authority is not the original one").isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> conversions.approve(view.id(), e.getId(), null)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> conversions.reject(view.id(), authority.getId(), " ")).hasMessageStartingWith("REMARKS_REQUIRED:");
        assertThat(conversions.awaiting(authority.getId())).extracting(LeaveConversionService.View::id).contains(view.id());
        assertThat(conversions.awaiting(approver.getId())).extracting(LeaveConversionService.View::id).doesNotContain(view.id());
        conversions.approve(view.id(), authority.getId(), "approved");
        Mockito.verify(routeMock, Mockito.never()).snapshot(Mockito.any(LeaveApplication.class));                                          // nothing was resolved afresh
        // a route-less (legacy) application cannot be routed: fail safe
        Employee f = regular("CR2", Gender.MALE); legacyBalances(f, TODAY.getYear());
        Long noRoute = create(f, "EL", TODAY.minusDays(8), TODAY.minusDays(6), details()); submit(noRoute); sanction(noRoute);
        assertThatThrownBy(() -> conversions.request(f.getId(), noRoute, targetId("HPL"), "x", null, null)).hasMessageStartingWith("CONVERSION_ROUTE_SNAPSHOT_MISSING:");
    }

    // ---- accounting ------------------------------------------------------------------------------------------------------------------------------

    @Test void legacyBalances_originalReversed_targetDebited_payrollAdjustmentWhenPayChanges_auditTrail() {
        Employee e = regular("CA1", Gender.MALE); legacyBalances(e, TODAY.getYear()); int year = TODAY.getYear();
        Long orig = sanctioned(e, "EL", TODAY.minusDays(5));
        assertThat(balanceRow(e, "EL", year).getUsedDays()).isEqualByComparingTo("3");
        var view = conversions.request(e.getId(), orig, targetId("HPL"), "medical grounds", null, null);
        var done = conversions.approve(view.id(), authority.getId(), "approved");
        assertThat(done.status()).isEqualTo("APPROVED"); assertThat(done.newApplicationId()).isNotNull();
        assertThat(status(orig)).as("the original stays on record, superseded").isEqualTo("CONVERTED");
        assertThat(jdbc.queryForObject("select count(*) from leave_applications where id = ?", Integer.class, orig)).isEqualTo(1);
        assertThat(balanceRow(e, "EL", year).getUsedDays()).as("original debit reversed").isEqualByComparingTo("0");
        assertThat(balanceRow(e, "HPL", year).getUsedDays()).as("converted leave debited once").isEqualByComparingTo("3");
        assertThat(status(done.newApplicationId())).isEqualTo("APPROVED");
        assertThat(jdbc.queryForObject("select converted_from_application_id from leave_applications where id = ?", Long.class, done.newApplicationId())).isEqualTo(orig);
        assertThat(jdbc.queryForObject("select pay_consequence from leave_applications where id = ?", String.class, done.newApplicationId())).isEqualTo("HALF_PAY");
        var adj = jdbc.queryForMap("select from_pay_consequence, to_pay_consequence, status, days from leave_payroll_adjustment_requirements where conversion_id = ?", view.id());
        assertThat(adj.get("from_pay_consequence")).isEqualTo("PAID"); assertThat(adj.get("to_pay_consequence")).isEqualTo("HALF_PAY"); assertThat(adj.get("status")).isEqualTo("PAYROLL_INTEGRATION_PENDING");
        assertThat(done.payrollAdjustmentPending()).isTrue();
        // audit: the requester, the approving authority, and the new application carry the actors
        assertThat(jdbc.queryForObject("select ab.employee_code from leave_application_actions a join employees ab on ab.id = a.action_by where a.application_id = ? and a.action_type = 'CONVERSION_REQUESTED'", String.class, orig)).isEqualTo(e.getEmployeeCode());
        assertThat(jdbc.queryForObject("select ab.employee_code from leave_application_actions a join employees ab on ab.id = a.action_by where a.application_id = ? and a.action_type = 'CONVERSION_APPROVED'", String.class, orig)).isEqualTo(authority.getEmployeeCode());
        assertThat(jdbc.queryForObject("select ab.employee_code from leave_application_actions a join employees ab on ab.id = a.action_by where a.application_id = ? and a.action_type = 'CONVERTED_FROM'", String.class, done.newApplicationId())).isEqualTo(authority.getEmployeeCode());
        // a converted leave cannot be converted twice (status CONVERTED), a second request is impossible
        assertThatThrownBy(() -> conversions.request(e.getId(), orig, targetId("CL"), "again", null, null)).hasMessageStartingWith("CONVERSION_NOT_ELIGIBLE:");
        assertThatThrownBy(() -> conversions.approve(view.id(), authority.getId(), null)).hasMessageStartingWith("CONVERSION_NOT_PENDING:");
    }

    @Test void samePayConsequence_noPayrollAdjustment() {
        Employee e = regular("CA2", Gender.MALE); legacyBalances(e, TODAY.getYear());
        Long orig = sanctioned(e, "EL", TODAY.minusDays(5));
        var view = conversions.request(e.getId(), orig, targetId("CL"), "casual after all", null, null);
        conversions.approve(view.id(), authority.getId(), null);
        assertThat(jdbc.queryForObject("select count(*) from leave_payroll_adjustment_requirements where conversion_id = ?", Integer.class, view.id())).isZero();
    }

    @Test void unifiedLedger_originalDebitStaysImmutable_reversedExactlyOnce_targetDebitedExactlyOnce_linked() {
        Employee e = regular("CL1", Gender.MALE); int year = TODAY.getYear();
        tx.executeWithoutResult(s -> {
            for (String code : List.of("EL", "HPL")) {
                LeaveBalance b = new LeaveBalance(e, type(code), year, BigDecimal.ZERO); b.setAuthorityState(LeaveAuthorityState.UNIFIED_ACTIVE); b = balances.saveAndFlush(b);
                statutory.credit(b, new BigDecimal("40"), BigDecimal.ZERO, LocalDate.of(year, 1, 1), "EL".equals(code) ? LeaveLedgerSource.EL_SEMI_ANNUAL_ACCRUAL : LeaveLedgerSource.HPL_SEMI_ANNUAL_ACCRUAL, null, "conversion test opening");
            }
        });
        Long orig = sanctioned(e, "EL", TODAY.minusDays(5));
        Long originalDebit = jdbc.queryForObject("select statutory_debit_entry_id from leave_applications where id = ?", Long.class, orig);
        assertThat(originalDebit).isNotNull();
        String before = jdbc.queryForObject("select md5(row(id, employee_id, leave_type_id, entry_date, delta_days, source)::text) from leave_ledger_entries where id = ?", String.class, originalDebit);
        var view = conversions.request(e.getId(), orig, targetId("HPL"), "medical", null, null);
        var done = conversions.approve(view.id(), authority.getId(), null);
        assertThat(jdbc.queryForObject("select md5(row(id, employee_id, leave_type_id, entry_date, delta_days, source)::text) from leave_ledger_entries where id = ?", String.class, originalDebit)).as("the original ledger row is untouched").isEqualTo(before);
        assertThat(jdbc.queryForObject("select count(*) from leave_ledger_entries where reversal_of_entry_id = ?", Integer.class, originalDebit)).as("reversed exactly once").isEqualTo(1);
        Long newDebit = jdbc.queryForObject("select statutory_debit_entry_id from leave_applications where id = ?", Long.class, done.newApplicationId());
        assertThat(newDebit).isNotNull().isNotEqualTo(originalDebit);
        assertThat(jdbc.queryForObject("select count(*) from leave_ledger_entries where id = ? and leave_type_id = ?", Integer.class, newDebit, type("HPL").getId())).as("converted leave debited exactly once, on the target head").isEqualTo(1);
        var row = jdbc.queryForMap("select original_reversal_ledger_entry_id, new_debit_ledger_entry_id, accounting_note from leave_conversion_requests where id = ?", view.id());
        assertThat(row.get("original_reversal_ledger_entry_id")).isEqualTo(jdbc.queryForObject("select id from leave_ledger_entries where reversal_of_entry_id = ?", Long.class, originalDebit));
        assertThat(row.get("new_debit_ledger_entry_id")).isEqualTo(newDebit); assertThat(row.get("accounting_note")).isEqualTo("LEDGER");
    }

    // ---- target revalidation -----------------------------------------------------------------------------------------------------------------------

    @Test void targetEligibilityIsRevalidated_genderService_andTheTargetBalanceIsChecked_nothingChangesOnFailure() {
        Employee e = regular("CT1", Gender.MALE); balance(e, "EL", TODAY.getYear(), "30"); balance(e, "HPL", TODAY.getYear(), "1");
        Long orig = sanctioned(e, "EL", TODAY.minusDays(5));
        assertThatThrownBy(() -> conversions.request(e.getId(), orig, targetId("MATERNITY"), "not admissible", null, null)).isInstanceOf(LeavePolicyService.PolicyViolation.class).hasMessageStartingWith("GENDER_NOT_ELIGIBLE:");
        assertThatThrownBy(() -> conversions.request(e.getId(), orig, targetId("CCL"), "no", null, null)).isInstanceOf(LeavePolicyService.PolicyViolation.class);
        var view = conversions.request(e.getId(), orig, targetId("HPL"), "3 days but 1 at credit", null, null);
        assertThatThrownBy(() -> conversions.approve(view.id(), authority.getId(), null)).isInstanceOf(InsufficientLeaveBalanceException.class);
        assertThat(status(orig)).as("rolled back: still sanctioned").isEqualTo("APPROVED");
        assertThat(balanceRow(e, "EL", TODAY.getYear()).getUsedDays()).isEqualByComparingTo("3");
        assertThat(jdbc.queryForObject("select status from leave_conversion_requests where id = ?", String.class, view.id())).isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("select count(*) from leave_applications where converted_from_application_id = ?", Integer.class, orig)).isZero();
        // a target that needs evidence needs it in the request
        Employee w = regular("CT2", Gender.FEMALE); legacyBalances(w, TODAY.getYear());
        Long wOrig = sanctioned(w, "EL", TODAY.minusDays(5));
        assertThatThrownBy(() -> conversions.request(w.getId(), wOrig, targetId("MISCARRIAGE"), "medical", null, null)).isInstanceOf(LeavePolicyService.PolicyViolation.class).hasMessageStartingWith("EVIDENCE_REQUIRED:");
        Long doc = document(w);
        var accepted = conversions.request(w.getId(), wOrig, targetId("MISCARRIAGE"), "medical", null, java.util.Map.of("MEDICAL_CERTIFICATE", doc));
        var done = conversions.approve(accepted.id(), authority.getId(), null);
        assertThat(jdbc.queryForObject("select verification_status from leave_application_evidence where application_id = ?", String.class, done.newApplicationId())).isEqualTo("VERIFIED");
        assertThat(jdbc.queryForObject("select accounting_mode from leave_applications where id = ?", String.class, done.newApplicationId())).isEqualTo("NON_DEBIT");
    }

    // ---- duplicates / concurrency ----------------------------------------------------------------------------------------------------------------

    @Test void duplicateRequestRejected_andCancellationFreesTheOriginal() {
        Employee e = regular("CD1", Gender.MALE); legacyBalances(e, TODAY.getYear());
        Long orig = sanctioned(e, "EL", TODAY.minusDays(5));
        var first = conversions.request(e.getId(), orig, targetId("HPL"), "one", null, null);
        assertThatThrownBy(() -> conversions.request(e.getId(), orig, targetId("CL"), "two", null, null)).isInstanceOf(BusinessRuleViolationException.class).hasMessageStartingWith("CONVERSION_ALREADY_REQUESTED:");
        assertThatThrownBy(() -> conversions.cancel(first.id(), authority.getId())).isInstanceOf(AccessDeniedException.class);
        assertThat(conversions.cancel(first.id(), e.getId()).status()).isEqualTo("CANCELLED");
        assertThat(conversions.request(e.getId(), orig, targetId("CL"), "again after withdrawal", null, null).status()).isEqualTo("PENDING");
    }

    @Test void concurrentDuplicateApproval_isSafe_exactlyOneConversion_oneReversal_oneDebit() throws Exception {
        Employee e = regular("CC1", Gender.MALE); legacyBalances(e, TODAY.getYear());
        Long orig = sanctioned(e, "EL", TODAY.minusDays(5));
        var view = conversions.request(e.getId(), orig, targetId("HPL"), "race", null, null);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Callable<Boolean> approve = () -> { try { conversions.approve(view.id(), authority.getId(), null); return true; } catch (RuntimeException ex) { return false; } };
            Future<Boolean> a = pool.submit(approve), b = pool.submit(approve);
            assertThat(List.of(a.get(), b.get())).as("exactly one approval wins").containsExactlyInAnyOrder(true, false);
        } finally { pool.shutdownNow(); }
        assertThat(jdbc.queryForObject("select count(*) from leave_applications where converted_from_application_id = ?", Integer.class, orig)).isEqualTo(1);
        assertThat(balanceRow(e, "EL", TODAY.getYear()).getUsedDays()).isEqualByComparingTo("0");
        assertThat(balanceRow(e, "HPL", TODAY.getYear()).getUsedDays()).as("debited once").isEqualByComparingTo("3");
        assertThat(jdbc.queryForObject("select count(*) from leave_payroll_adjustment_requirements where conversion_id = ?", Integer.class, view.id())).isEqualTo(1);
    }
}
