package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Extraordinary Leave, Leave Not Due, Educational and Sabbatical Leave (JCI Leave Policy 4.2.5, 5 and 6): long absences with service / age / limit rules, unpaid or advance-HPL accounting and Service Book entries. */
@SpringBootTest
class LeavePolicyLongAbsenceIT extends LeavePolicyFixture {
    @Autowired LeaveAdvanceLiabilityService liabilities; @Autowired LeaveServiceBookPostingService serviceBookPosting; @Autowired ApprovedEolReductionProvider eolReduction;
    @Autowired StatutoryLeaveAccrualService accrual; @Autowired StatutoryLeaveLedgerService statutory;

    private static void violates(Runnable r, String code) { assertThatThrownBy(r::run).isInstanceOf(LeavePolicyService.PolicyViolation.class).hasMessageStartingWith(code + ":"); }

    private Employee joinedOn(String prefix, LocalDate joining) { return employee(prefix, Gender.MALE, EmploymentCategory.REGULAR, joining, LocalDate.of(2005, 1, 1)); }

    /** An APPROVED application written directly (history that a scenario needs), through the entity - the same row the workflow would leave. */
    private Long approvedRow(Employee e, String code, LocalDate start, LocalDate end, java.util.Map<String, Object> details) {
        return tx.execute(s -> {
            LeaveApplication a = new LeaveApplication(e, type(code), start, end, calendarDays(start, end), "history");
            a.setStatus(LeaveApplicationStatus.APPROVED); a.setWorkflowStage(LeaveWorkflowStage.SANCTIONED); a.setCategoryDetails(details);
            return applications.saveAndFlush(a).getId();
        });
    }

    // ---- Extraordinary Leave ----------------------------------------------------------------------------------------------------------------------

    @Test void eol_purposeRequired_qualifyingServiceFiveYearsAndSixMonthMinimum_forThePurposeBasedEol_boundaries() {
        Employee ok = joinedOn("EOA", BASE.minusYears(5)), oneDayShort = joinedOn("EOB", BASE.minusYears(5).plusDays(1));
        violates(() -> create(ok, "EOL", BASE, BASE.plusDays(9), details()), "EOL_PURPOSE_REQUIRED");
        java.util.Map<String, Object> purpose = details("purpose", "PURPOSE_WITHOUT_PAY_AND_ALLOWANCES");
        create(ok, "EOL", BASE, BASE.plusMonths(6).minusDays(1), purpose);                                                          // exactly six months, exactly five years' service
        violates(() -> create(ok, "EOL", BASE.plusYears(2), BASE.plusYears(2).plusMonths(6).minusDays(2), purpose), "SPELL_BELOW_MINIMUM");   // one day short of six months
        violates(() -> create(oneDayShort, "EOL", BASE, BASE.plusMonths(6).minusDays(1), purpose), "INSUFFICIENT_SERVICE");
        // the general Extraordinary Leave (no other leave admissible / written request) has no service or minimum-spell requirement
        assertThat(create(oneDayShort, "EOL", BASE, BASE.plusDays(4), details("purpose", "NO_OTHER_LEAVE_ADMISSIBLE"))).isNotNull();
    }

    @Test void eol_academicFellowshipUpTo90Days() {
        Employee e = joinedOn("EOF", BASE.minusYears(6));
        create(e, "EOL", BASE, BASE.plusDays(89), details("purpose", "ACADEMIC_FELLOWSHIP"));                                        // 90 days
        violates(() -> create(e, "EOL", BASE.plusYears(1), BASE.plusYears(1).plusDays(90), details("purpose", "ACADEMIC_FELLOWSHIP")), "SPELL_EXCEEDS_MAXIMUM");   // 91
    }

    @Test void eol_fiveYearsInEntireService_andSpellsIntervenedByOtherLeaveAreOneContinuousSpell() {
        Employee e = joinedOn("EOG", BASE.minusYears(20));
        live(e, "EOL", BASE, BASE.plusDays(1799), details("purpose", "APPLIED_IN_WRITING"));                                         // 1800 days
        create(e, "EOL", BASE.plusYears(6), BASE.plusYears(6).plusDays(24), details("purpose", "APPLIED_IN_WRITING"));                // +25 = 1825 exactly: allowed
        violates(() -> live(e, "EOL", BASE.plusYears(6), BASE.plusYears(6).plusDays(25), details("purpose", "APPLIED_IN_WRITING")), "CAREER_LIMIT_EXCEEDED");   // +26 = 1826
        // two EOL spells with another kind of leave between them count as ONE continuous spell (the intervening leave counts towards the limit)
        Employee c = joinedOn("EOH", BASE.minusYears(20));
        LocalDate first = BASE, firstEnd = BASE.plusDays(999), gapStart = firstEnd.plusDays(1), gapEnd = gapStart.plusDays(29), second = gapEnd.plusDays(1);
        approvedRow(c, "EOL", first, firstEnd, details("purpose", "APPLIED_IN_WRITING"));                                            // 1000
        approvedRow(c, "EL", gapStart, gapEnd, details());                                                                            // 30 days of EL in between
        violates(() -> create(c, "EOL", second, second.plusDays(795), details("purpose", "APPLIED_IN_WRITING")), "CAREER_LIMIT_EXCEEDED");   // 1000 + 30 + 796 = 1826
        create(c, "EOL", second, second.plusDays(794), details("purpose", "APPLIED_IN_WRITING"));                                     // 1000 + 30 + 795 = 1825
    }

    @Test void eol_isUnpaid_authorityIsTheCmdRole_serviceBookEntryOnceAndCompensatedOnCancellation_incrementFlag() {
        Employee e = joinedOn("EOI", BASE.minusYears(8));
        Long id = create(e, "EOL", BASE, BASE.plusDays(29), details("purpose", "APPLIED_IN_WRITING"));
        LeaveApplication a = load(id);
        assertThat(a.getPayConsequence()).isEqualTo("UNPAID"); assertThat(a.getAccountingMode()).isEqualTo("NON_DEBIT");
        assertThat(a.getPolicySnapshot()).containsEntry("authorityRoleCode", "MANAGING_DIRECTOR").containsEntry("countsForIncrement", false).containsEntry("serviceBookEvent", true);
        submit(id); sanction(id);
        assertThat(count("select count(*) from employee_service_book where leave_source_type='LEAVE_APPLICATION' and leave_source_id=? and event_type='EOL_LWP'", id)).isEqualTo(1);
        assertThat(Boolean.TRUE.equals(tx.execute(s -> serviceBookPosting.post(load(id), false, "retry")))).as("a retry never posts twice").isFalse();
        assertThat(jdbc.queryForObject("select event_description from employee_service_book where leave_source_id=? and event_type='EOL_LWP'", String.class, id)).contains("does not count for increment");
        assertThat(count("select count(*) from leave_balances where employee_id=?", e.getId())).isZero();
        leaveService.cancel(id);
        assertThat(count("select count(*) from employee_service_book where leave_source_id=? and event_type='EOL_LWP_CANCELLED'", id)).as("compensating entry, original untouched").isEqualTo(1);
        assertThat(count("select count(*) from employee_service_book where leave_source_id=? and event_type='EOL_LWP'", id)).isEqualTo(1);
        // sickness on a medical certificate counts for increment - and needs the certificate at submission
        Long sick = create(e, "EOL", BASE.plusMonths(3), BASE.plusMonths(3).plusDays(9), details("purpose", "SICKNESS_ON_MEDICAL_CERTIFICATE"));
        assertThat(load(sick).getPolicySnapshot()).containsEntry("countsForIncrement", true);
        violates(() -> submit(sick), "EVIDENCE_REQUIRED");
    }

    @Test void eol_qualifiesTheHalfYearlyElCredit_reduction_theHplRuleIsDiesNonOnly_seeLeaveAccrualEngineIT() {
        Employee e = joinedOn("EOJ", BASE.minusYears(20));
        approvedRow(e, "EOL", LocalDate.of(2041, 6, 20), LocalDate.of(2041, 7, 10), details("purpose", "APPLIED_IN_WRITING"));           // 11 days in H1 (20-30 Jun), 10 in H2
        assertThat(eolReduction.qualifyingDays(e, LocalDate.of(2041, 1, 1), LocalDate.of(2041, 6, 30))).isEqualByComparingTo("11");
        assertThat(eolReduction.qualifyingDays(e, LocalDate.of(2041, 7, 1), LocalDate.of(2041, 12, 31))).isEqualByComparingTo("10");
        assertThat(eolReduction.qualifyingDays(e, LocalDate.of(2040, 1, 1), LocalDate.of(2040, 12, 31))).isZero();
    }

    // ---- Leave Not Due --------------------------------------------------------------------------------------------------------------------------

    @Test void lnd_isRoutedThroughTheExistingSanctionMatrix_noSeparateAuthority_advanceHpl_halfPay() {
        Employee e = young("LNA", Gender.MALE);
        Long id = create(e, "LND", BASE, BASE.plusDays(29), details("medicalGrounds", true));
        evidence(id, e, "MEDICAL_CERTIFICATE", regular("LNH", Gender.FEMALE));
        assertThat(load(id).getAccountingMode()).isEqualTo("ADVANCE_HPL"); assertThat(load(id).getPayConsequence()).isEqualTo("HALF_PAY");
        assertThat(load(id).getPolicySnapshot()).containsEntry("authorityConfirmed", true).containsEntry("payrollIntegrationPending", true);
        assertThat(load(id).getPolicySnapshot().get("authorityRoleCode")).as("no LND-specific authority: the established matrix decides").isNull();
        submit(id);
        assertThat(load(id).getStatus()).isEqualTo(LeaveApplicationStatus.PENDING_APPROVAL);
    }

    @Test void lnd_onlyOnMedicalGrounds_onlyWithNoHplAtCredit_360DaysInEntireService_notWithPreparatoryLeave() {
        Employee e = young("LNB", Gender.MALE);
        violates(() -> create(e, "LND", BASE, BASE.plusDays(9), details("medicalGrounds", false)), "LND_MEDICAL_GROUNDS_REQUIRED");
        Employee withHpl = young("LNC", Gender.MALE); balance(withHpl, "HPL", 2041, "5");
        violates(() -> create(withHpl, "LND", BASE, BASE.plusDays(9), details("medicalGrounds", true)), "HPL_BALANCE_AVAILABLE");
        Employee career = young("LND", Gender.MALE); approvedRow(career, "LND", BASE.minusYears(3), BASE.minusYears(3).plusDays(299), details("medicalGrounds", true));   // 300 days already
        create(career, "LND", BASE, BASE.plusDays(59), details("medicalGrounds", true));                                                                                    // +60 = 360
        violates(() -> create(career, "LND", BASE.plusYears(1), BASE.plusYears(1).plusDays(60), details("medicalGrounds", true)), "CAREER_LIMIT_EXCEEDED");                // +61
        Employee prep = young("LNE", Gender.MALE); approvedRow(prep, "EL", BASE, BASE.plusDays(200), details("preparatoryToRetirement", true));
        violates(() -> create(prep, "LND", BASE.plusDays(100), BASE.plusDays(120), details("medicalGrounds", true)), "LND_NOT_WITH_PREPARATORY_LEAVE");
        // the maternity / adoption continuation exemption (no medical certificate) is for female staff only
        violates(() -> create(e, "LND", BASE, BASE.plusDays(9), details("medicalGrounds", true, "continuationOfMaternityOrAdoption", true)), "GENDER_NOT_ELIGIBLE");
    }

    @Test void lnd_isHplTakenInAdvance_liabilityIsIdempotent_settledAgainstLaterHplCredit_neverReversedOnceSettled() {
        Employee e = young("LNF", Gender.MALE);
        Long id = approvedRow(e, "LND", BASE, BASE.plusDays(9), details("medicalGrounds", true));                                   // 10 days
        LeaveApplication a = load(id);
        assertThat(Boolean.TRUE.equals(tx.execute(s -> liabilities.recordOnSanction(load(id))))).isTrue(); assertThat(Boolean.TRUE.equals(tx.execute(s -> liabilities.recordOnSanction(load(id))))).as("a retry never double-books").isFalse();
        assertThat(liabilities.outstanding(e.getId())).isEqualByComparingTo("10");
        assertThat(liabilities.settleAgainstCredit(e.getId(), new BigDecimal("4"), "HPL-2042-H1")).isEqualByComparingTo("4");
        assertThat(liabilities.settleAgainstCredit(e.getId(), new BigDecimal("4"), "HPL-2042-H1")).as("same source: idempotent").isEqualByComparingTo("0");
        assertThat(liabilities.outstanding(e.getId())).isEqualByComparingTo("6");
        assertThatThrownBy(() -> liabilities.cancel(a)).isInstanceOf(BusinessRuleViolationException.class).hasMessageContaining("LND_CANCELLATION_AFTER_SETTLEMENT_NOT_SUPPORTED");
        assertThat(liabilities.settleAgainstCredit(e.getId(), new BigDecimal("20"), "HPL-2042-H2")).isEqualByComparingTo("6");
        assertThat(jdbc.queryForObject("select status from leave_advance_liabilities where application_id=?", String.class, id)).isEqualTo("SETTLED");
    }

    @Test void lnd_hplAccrualCreditIsReducedByTheOutstandingLeaveNotDue() {
        Employee e = employee("LNG", Gender.MALE, EmploymentCategory.REGULAR, LocalDate.of(2010, 1, 1), LocalDate.of(1980, 1, 1));
        Long id = approvedRow(e, "LND", BASE, BASE.plusDays(3), details("medicalGrounds", true));                                   // 4 days in advance
        liabilities.recordOnSanction(load(id));
        tx.executeWithoutResult(s -> { LeaveBalance b = new LeaveBalance(e, type("HPL"), 2042, BigDecimal.ZERO); b.setAuthorityState(LeaveAuthorityState.UNIFIED_ACTIVE); balances.saveAndFlush(b); });
        accrual.run(LocalDate.of(2042, 1, 1), null);
        assertThat(liabilities.outstanding(e.getId())).as("the 10-day half-yearly HPL credit absorbed the 4 advance days").isZero();
        assertThat(jdbc.queryForObject("select credited_days from leave_balances where employee_id=? and leave_type_id=? and year=2042", BigDecimal.class, e.getId(), type("HPL").getId())).isEqualByComparingTo("6");
    }

    // ---- Educational Leave ----------------------------------------------------------------------------------------------------------------------

    private java.util.Map<String, Object> course(Object... extra) {
        java.util.Map<String, Object> m = details("course", "M.Tech Jute Technology", "institution", "Test Institute", "connectedWithDuties", true);
        for (int i = 0; i < extra.length; i += 2) m.put((String) extra[i], extra[i + 1]); return m;
    }

    @Test void educational_fiveYearsService_28MonthsMaximum_phd36_notForStudiesAbroadWhenAvailableInIndia_unpaid() {
        Employee ok = joinedOn("EDA", BASE.minusYears(5)), tooNew = joinedOn("EDB", BASE.minusYears(5).plusDays(1));
        violates(() -> create(tooNew, "EDUCATIONAL", BASE, BASE.plusMonths(6), course()), "INSUFFICIENT_SERVICE");
        create(ok, "EDUCATIONAL", BASE, BASE.plusMonths(28).minusDays(1), course());                                                 // exactly 28 months
        violates(() -> create(ok, "EDUCATIONAL", BASE, BASE.plusMonths(28), course()), "SPELL_EXCEEDS_MAXIMUM");   // 28 months + 1 day
        Long phd = create(ok, "EDUCATIONAL", BASE, BASE.plusMonths(36).minusDays(1), course("phd", true));   // 36 months for a PhD
        assertThat(load(phd).getPayConsequence()).isEqualTo("UNPAID");
        violates(() -> create(ok, "EDUCATIONAL", BASE, BASE.plusMonths(36), course("phd", true)), "SPELL_EXCEEDS_MAXIMUM");
        violates(() -> create(ok, "EDUCATIONAL", BASE, BASE.plusMonths(6), course("studyAbroad", true, "sameFacilityInIndia", true)), "SAME_FACILITY_AVAILABLE_IN_INDIA");
        violates(() -> create(ok, "EDUCATIONAL", BASE, BASE.plusMonths(6), details("course", "x", "institution", "y", "connectedWithDuties", false)), "COURSE_NOT_CONNECTED_WITH_DUTIES");
    }

    @Test void educational_admissionAtSubmission_studyReportBeforeResumption_serviceBookEntry() {
        Employee e = joinedOn("EDC", BASE.minusYears(9)); Employee hr = regular("EDH", Gender.FEMALE);
        Long id = create(e, "EDUCATIONAL", BASE, BASE.plusMonths(3).minusDays(1), course());
        violates(() -> submit(id), "EVIDENCE_REQUIRED");
        evidence(id, e, "COURSE_ADMISSION", hr); submit(id); sanction(id);
        assertThat(count("select count(*) from employee_service_book where leave_source_id=? and event_type='EDUCATIONAL_LEAVE'", id)).isEqualTo(1);
        LocalDate back = BASE.plusMonths(3);
        violates(() -> workflow.recordResumption(id, back, e.getId()), "EVIDENCE_REQUIRED");                                          // the study report is missing
        violates(() -> workflow.recordResumption(id, BASE.plusMonths(1), e.getId()), "REJOINING_BEFORE_EXPIRY_NEEDS_PERMISSION");
        workflow.attachEvidence(id, "STUDY_REPORT", document(e), e.getId());
        workflow.recordResumption(id, back, e.getId());
        assertThat(load(id).getActualResumptionDate()).isEqualTo(back);
        assertThatThrownBy(() -> workflow.recordResumption(id, back, e.getId())).hasMessageContaining("RESUMPTION_ALREADY_RECORDED");
        assertThatThrownBy(() -> workflow.recordResumption(id, back, hr.getId())).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
    }

    // ---- Sabbatical Leave -----------------------------------------------------------------------------------------------------------------------

    @Test void sabbatical_fiveYearsService_notMoreThan54YearsOfAge_boundaries() {
        LocalDate start = BASE;
        Employee ageOk = employee("SBA", Gender.MALE, EmploymentCategory.REGULAR, start.minusYears(5), start.minusYears(55).plusDays(1));      // 54 years and 364 days: still 54
        Employee ageOver = employee("SBB", Gender.MALE, EmploymentCategory.REGULAR, start.minusYears(5), start.minusYears(55));                // turned 55 on the start date
        create(ageOk, "SABBATICAL", start, start.plusDays(364), details());
        violates(() -> create(ageOver, "SABBATICAL", start, start.plusDays(364), details()), "AGE_LIMIT_EXCEEDED");
        Employee youngService = employee("SBC", Gender.MALE, EmploymentCategory.REGULAR, start.minusYears(5).plusDays(1), LocalDate.of(1985, 1, 1));
        violates(() -> create(youngService, "SABBATICAL", start, start.plusDays(364), details()), "INSUFFICIENT_SERVICE");
    }

    @Test void sabbatical_twoSpellsOf365Days_730InService_notWhileUnderSuspensionOrProceedings_hodAuthority_payUnconfirmed() {
        Employee e = employee("SBD", Gender.MALE, EmploymentCategory.REGULAR, BASE.minusYears(10), BASE.minusYears(45));
        violates(() -> create(e, "SABBATICAL", BASE, BASE.plusDays(365), details()), "SPELL_EXCEEDS_MAXIMUM");                          // 366 days
        Long first = live(e, "SABBATICAL", BASE, BASE.plusDays(364), details());
        assertThat(load(first).getPolicySnapshot().get("authorityRoleCode")).as("existing matrix, no HoD-specific route (an HoD is Manager-and-above)").isNull();
        assertThat(load(first).getPayConsequence()).as("CONFIRMED unpaid, no pay or allowances").isEqualTo("UNPAID");
        live(e, "SABBATICAL", BASE.plusYears(3), BASE.plusYears(3).plusDays(364), details());                                            // second spell
        violates(() -> create(e, "SABBATICAL", BASE.plusYears(6), BASE.plusYears(6).plusDays(9), details()), "CAREER_LIMIT_EXCEEDED");   // 730 days already granted
        Employee shortSpells = employee("SBG", Gender.MALE, EmploymentCategory.REGULAR, BASE.minusYears(10), BASE.minusYears(45));
        live(shortSpells, "SABBATICAL", BASE, BASE.plusDays(9), details()); live(shortSpells, "SABBATICAL", BASE.plusYears(1), BASE.plusYears(1).plusDays(9), details());
        violates(() -> create(shortSpells, "SABBATICAL", BASE.plusYears(2), BASE.plusYears(2).plusDays(9), details()), "SPELL_COUNT_EXCEEDED");   // at most two spells
        Employee proceedings = employee("SBE", Gender.MALE, EmploymentCategory.REGULAR, BASE.minusYears(10), BASE.minusYears(45));
        jdbc.update("insert into disciplinary_cases (case_number, employee_id, case_type, status) values (?, ?, 'CONDUCT_RULES', 'INQUIRY_IN_PROGRESS')", "LP-" + seq, proceedings.getId());
        violates(() -> create(proceedings, "SABBATICAL", BASE, BASE.plusDays(30), details()), "SUSPENSION_OR_PROCEEDINGS_PENDING");
        Employee suspended = employee("SBF", Gender.MALE, EmploymentCategory.REGULAR, BASE.minusYears(10), BASE.minusYears(45));
        jdbc.update("insert into employee_suspension_records (employee_id, suspension_order_no, suspension_order_date, effective_from, hq_station) values (?, ?, ?, ?, 'X')", suspended.getId(), "LP-S-" + seq, java.sql.Date.valueOf(BASE.minusDays(5)), java.sql.Date.valueOf(BASE.minusDays(5)));
        violates(() -> create(suspended, "SABBATICAL", BASE, BASE.plusDays(30), details()), "SUSPENSION_OR_PROCEEDINGS_PENDING");
    }
}
