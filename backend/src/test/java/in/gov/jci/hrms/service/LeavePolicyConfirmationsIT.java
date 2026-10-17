package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.LeaveApplicationPreviewRequest;
import in.gov.jci.hrms.entity.*;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/** The confirmed business decisions: Special Casual Leave ground rules, Extraordinary (medical) Leave, surviving-children counts, Leave Not Due ceiling / temporary staff, Educational 3-year block, Sabbatical accrual, staff-level Compensatory Leave, LND separation guard, and the use of the existing sanction resolver. */
@SpringBootTest
class LeavePolicyConfirmationsIT extends LeavePolicyFixture {
    @Autowired StatutoryLeaveAccrualService accrual; @Autowired ApprovedEolReductionProvider reductions; @Autowired LeaveAdvanceLiabilityService liabilities; @Autowired ExitClearanceService exits;

    private static void violates(Runnable r, String code) { assertThatThrownBy(r::run).isInstanceOf(LeavePolicyService.PolicyViolation.class).hasMessageStartingWith(code + ":"); }
    private static final LocalDate MON = BASE.plusDays(7);      // a Monday

    // ---- Special Casual Leave --------------------------------------------------------------------------------------------------------------------

    @Test void scl_fullPay_onDuty() {
        Employee e = regular("SCP", Gender.MALE);
        Long id = create(e, "SCL", MON, MON, details("ground", "OTHER_PURPOSES"));
        assertThat(load(id).getPayConsequence()).isEqualTo("PAID"); assertThat(load(id).getAccountingMode()).isEqualTo("NON_DEBIT");
        assertThat(count("select count(*) from leave_balances where employee_id = ?", e.getId())).isZero();
    }

    @Test void scl_vasectomy_sixWorkingDays_twelveWithMedicalExtension_thirteenRejected() {
        Employee e = regular("SCV", Gender.MALE); Employee hr = regular("SCH", Gender.FEMALE);
        java.util.Map<String, Object> std = details("ground", "FAMILY_PLANNING", "procedure", "VASECTOMY");
        create(e, "SCL", MON, MON.plusDays(7), std);                                                                                    // Mon..next Mon = 6 working days
        violates(() -> create(e, "SCL", MON, MON.plusDays(8), std), "SCL_LIMIT_EXCEEDED");                                             // 7 working days
        java.util.Map<String, Object> ext = details("ground", "FAMILY_PLANNING", "procedure", "VASECTOMY", "medicalExtension", true);
        Long twelve = create(e, "SCL", MON, MON.plusDays(15), ext);                                                                     // 12 working days
        violates(() -> create(e, "SCL", MON, MON.plusDays(16), ext), "SCL_LIMIT_EXCEEDED");                                            // 13
        violates(() -> submit(twelve), "EVIDENCE_REQUIRED");                                                                            // medical grounds must be evidenced
        evidence(twelve, e, "MEDICAL_EXTENSION_CERTIFICATE", hr); submit(twelve);
        violates(() -> sanction(twelve), "EVIDENCE_REQUIRED");                                                                          // the procedure certificate is needed before sanction
        evidence(twelve, e, "PROCEDURE_CERTIFICATE", hr); sanction(twelve);
        assertThat(load(twelve).getStatus()).isEqualTo(LeaveApplicationStatus.APPROVED);
        violates(() -> create(e, "SCL", MON, MON.plusDays(3), details("ground", "FAMILY_PLANNING")), "SCL_PROCEDURE_REQUIRED");
    }

    @Test void scl_tubectomyAndLaparoscopy_fourteenDays() {
        Employee e = regular("SCT", Gender.FEMALE);
        for (String procedure : new String[]{"TUBECTOMY", "LAPAROSCOPY"}) {
            create(e, "SCL", MON, MON.plusDays(13), details("ground", "FAMILY_PLANNING", "procedure", procedure));                       // 14 days
            violates(() -> create(e, "SCL", MON, MON.plusDays(14), details("ground", "FAMILY_PLANNING", "procedure", procedure)), "SCL_LIMIT_EXCEEDED");   // 15
        }
    }

    @Test void scl_sportsAndCultural_thirtyDaysAYearEach_perGround_levelRequired() {
        Employee e = regular("SCS", Gender.MALE);
        violates(() -> create(e, "SCL", MON, MON, details("ground", "SPORTS_EVENTS")), "SCL_REPRESENTATION_LEVEL_REQUIRED");
        violates(() -> create(e, "SCL", MON, MON, details("ground", "SPORTS_EVENTS", "representationLevel", "DISTRICT")), "SCL_REPRESENTATION_LEVEL_REQUIRED");
        live(e, "SCL", MON, MON.plusDays(19), details("ground", "SPORTS_EVENTS", "representationLevel", "NATIONAL"));                    // 20 days
        live(e, "SCL", MON.plusDays(40), MON.plusDays(49), details("ground", "SPORTS_EVENTS", "representationLevel", "STATE"));          // +10 = 30
        violates(() -> create(e, "SCL", MON.plusDays(80), MON.plusDays(80), details("ground", "SPORTS_EVENTS", "representationLevel", "STATE")), "SCL_ANNUAL_LIMIT_EXCEEDED");   // 31st
        live(e, "SCL", MON.plusDays(90), MON.plusDays(119), details("ground", "CULTURAL_ACTIVITIES", "representationLevel", "INTER_PSU"));   // cultural has its own 30
        violates(() -> create(e, "SCL", MON.plusDays(130), MON.plusDays(130), details("ground", "CULTURAL_ACTIVITIES", "representationLevel", "ZONAL")), "SCL_ANNUAL_LIMIT_EXCEEDED");
        assertThat(count("select count(*) from leave_balances where employee_id = ?", e.getId())).as("annual usage is tracked from the applications, never a fake balance").isZero();
        // the next calendar year starts afresh
        create(e, "SCL", MON.plusYears(1), MON.plusYears(1).plusDays(29), details("ground", "SPORTS_EVENTS", "representationLevel", "NATIONAL"));
    }

    @Test void scl_election_exactlyOneDay_thePollingDay_outsideStation() {
        Employee e = regular("SCE", Gender.MALE);
        create(e, "SCL", MON, MON, details("ground", "ELECTIONS", "pollingDate", MON.toString(), "outsideStation", true));
        violates(() -> create(e, "SCL", MON, MON.plusDays(1), details("ground", "ELECTIONS", "pollingDate", MON.toString(), "outsideStation", true)), "SCL_ELECTION_ONE_DAY");
        violates(() -> create(e, "SCL", MON.plusDays(1), MON.plusDays(1), details("ground", "ELECTIONS", "pollingDate", MON.toString(), "outsideStation", true)), "SCL_ELECTION_ONE_DAY");
        violates(() -> create(e, "SCL", MON, MON, details("ground", "ELECTIONS", "pollingDate", MON.toString())), "SCL_ELECTION_DETAILS_REQUIRED");
    }

    @Test void scl_naturalCalamity_supportedShutdownPeriodOnly_notificationRequired() {
        Employee e = regular("SCC", Gender.MALE); Employee hr = regular("SCD", Gender.FEMALE);
        java.util.Map<String, Object> d = details("ground", "NATURAL_CALAMITIES_BANDHS", "shutdownFrom", MON.toString(), "shutdownTo", MON.plusDays(3).toString());
        Long ok = create(e, "SCL", MON, MON.plusDays(3), d);                                                                              // the whole notified shutdown
        create(e, "SCL", MON.plusDays(1), MON.plusDays(2), d);
        violates(() -> create(e, "SCL", MON, MON.plusDays(4), d), "SCL_EXCEEDS_SHUTDOWN_PERIOD");
        violates(() -> create(e, "SCL", MON.minusDays(1), MON.plusDays(3), d), "SCL_EXCEEDS_SHUTDOWN_PERIOD");
        violates(() -> create(e, "SCL", MON, MON, details("ground", "NATURAL_CALAMITIES_BANDHS")), "SCL_SHUTDOWN_PERIOD_REQUIRED");
        violates(() -> submit(ok), "EVIDENCE_REQUIRED");                                                                                   // District Administration / Head of Office notification
        evidence(ok, e, "CALAMITY_NOTIFICATION", hr); submit(ok);
    }

    @Test void scl_differentlyAbled_tenDaysAYear_needsAVerifiedPwbdCertificate() {
        Employee e = regular("SCA", Gender.MALE);
        java.util.Map<String, Object> d = details("ground", "DIFFERENTLY_ABLED_CG_EMPLOYEES", "purpose", "CONFERENCE");
        violates(() -> create(e, "SCL", MON, MON.plusDays(4), d), "DIFFERENTLY_ABLED_NOT_ESTABLISHED");
        jdbc.update("insert into employee_documents (employee_id, document_category, document_title, file_s3_key, is_verified) values (?, 'PWBD_CERT', 'pwbd', ?, true)", e.getId(), "test/pwbd/" + e.getId());
        violates(() -> create(e, "SCL", MON, MON.plusDays(4), details("ground", "DIFFERENTLY_ABLED_CG_EMPLOYEES")), "SCL_PURPOSE_REQUIRED");
        live(e, "SCL", MON, MON.plusDays(9), d);                                                                                            // 10 days
        violates(() -> create(e, "SCL", MON.plusDays(30), MON.plusDays(30), d), "SCL_ANNUAL_LIMIT_EXCEEDED");                            // 11th
        Employee unverified = regular("SCB", Gender.MALE);
        jdbc.update("insert into employee_documents (employee_id, document_category, document_title, file_s3_key, is_verified) values (?, 'PWBD_CERT', 'pwbd', ?, false)", unverified.getId(), "test/pwbd/u" + unverified.getId());
        violates(() -> create(unverified, "SCL", MON, MON, d), "DIFFERENTLY_ABLED_NOT_ESTABLISHED");
    }

    // ---- Extraordinary Leave: medical EOL ---------------------------------------------------------------------------------------------------------

    @Test void eol_medical_needsNeitherFiveYearsNorSixMonths_butNeedsTheCertificate_andNoOtherAdmissibleLeaveOrAWrittenRequest() {
        Employee e = employee("EOM", Gender.MALE, EmploymentCategory.REGULAR, BASE.minusYears(1), LocalDate.of(2005, 1, 1)); Employee hr = regular("EOH", Gender.FEMALE);
        java.util.Map<String, Object> medical = details("purpose", "SICKNESS_ON_MEDICAL_CERTIFICATE");
        Long id = create(e, "EOL", BASE, BASE.plusDays(9), medical);                                                                        // 1 year of service, 10 days
        assertThat(load(id).getPolicySnapshot()).containsEntry("countsForIncrement", true);
        violates(() -> submit(id), "EVIDENCE_REQUIRED");
        evidence(id, e, "MEDICAL_CERTIFICATE", hr); submit(id); sanction(id);
        assertThat(load(id).getPayConsequence()).isEqualTo("UNPAID");
        // the purpose-based thresholds do NOT apply to it (they do to a discretionary purpose: same employee, same days)
        violates(() -> create(e, "EOL", BASE.plusYears(1), BASE.plusYears(1).plusDays(9), details("purpose", "PURPOSE_WITHOUT_PAY_AND_ALLOWANCES")), "INSUFFICIENT_SERVICE");
        // another kind of leave is admissible (EL at credit) and no written request -> not granted; with the written request it is
        Employee withEl = employee("EON", Gender.MALE, EmploymentCategory.REGULAR, BASE.minusYears(1), LocalDate.of(2005, 1, 1)); balance(withEl, "EL", 2041, "10");
        violates(() -> create(withEl, "EOL", BASE, BASE.plusDays(9), medical), "EOL_OTHER_LEAVE_ADMISSIBLE");
        create(withEl, "EOL", BASE, BASE.plusDays(9), details("purpose", "SICKNESS_ON_MEDICAL_CERTIFICATE", "appliedInWriting", true));
    }

    // ---- surviving children ----------------------------------------------------------------------------------------------------------------------

    @Test void maternity_zeroOrOneExistingChild_allowed_twoRejected_newbornNotCounted() {
        LocalDate delivery = BASE.plusDays(30);
        Employee none = regular("MZ0", Gender.FEMALE), one = regular("MZ1", Gender.FEMALE), two = regular("MZ2", Gender.FEMALE), newborn = regular("MZN", Gender.FEMALE), twoPlus = regular("MZP", Gender.FEMALE);
        create(none, "MATERNITY", BASE, BASE.plusDays(181), details());
        child(one, BASE.minusYears(3), FamilyRelationshipType.SON);
        create(one, "MATERNITY", BASE, BASE.plusDays(181), details());
        child(two, BASE.minusYears(6), FamilyRelationshipType.SON); child(two, BASE.minusYears(3), FamilyRelationshipType.DAUGHTER);
        violates(() -> create(two, "MATERNITY", BASE, BASE.plusDays(181), details()), "CHILDREN_LIMIT_EXCEEDED");
        // the child born on the delivery date is not an existing child for the pre-birth test
        child(newborn, BASE.minusYears(3), FamilyRelationshipType.SON); child(newborn, delivery, FamilyRelationshipType.DAUGHTER);
        create(newborn, "MATERNITY", BASE, BASE.plusDays(181), details("deliveryDate", delivery.toString()));
        child(twoPlus, BASE.minusYears(6), FamilyRelationshipType.SON); child(twoPlus, BASE.minusYears(3), FamilyRelationshipType.SON); child(twoPlus, delivery, FamilyRelationshipType.DAUGHTER);
        violates(() -> create(twoPlus, "MATERNITY", BASE, BASE.plusDays(181), details("deliveryDate", delivery.toString())), "CHILDREN_LIMIT_EXCEEDED");
    }

    @Test void paternity_zeroOrOnePriorChild_allowed_twoRejected_newbornNotCounted() {
        LocalDate delivery = BASE.plusDays(30);
        java.util.Map<String, Object> d = details("deliveryDate", delivery.toString());
        Employee none = regular("PN0", Gender.MALE), one = regular("PN1", Gender.MALE), two = regular("PN2", Gender.MALE), newborn = regular("PNN", Gender.MALE);
        create(none, "PATERNITY", delivery, delivery.plusDays(14), d);
        child(one, delivery.minusYears(3), FamilyRelationshipType.SON);
        create(one, "PATERNITY", delivery, delivery.plusDays(14), d);
        child(two, delivery.minusYears(6), FamilyRelationshipType.SON); child(two, delivery.minusYears(3), FamilyRelationshipType.SON);
        violates(() -> create(two, "PATERNITY", delivery, delivery.plusDays(14), d), "CHILDREN_LIMIT_EXCEEDED");
        child(newborn, delivery.minusYears(3), FamilyRelationshipType.SON); child(newborn, delivery, FamilyRelationshipType.DAUGHTER);          // the newborn is already recorded
        create(newborn, "PATERNITY", delivery, delivery.plusDays(14), d);
    }

    // ---- Leave Not Due ---------------------------------------------------------------------------------------------------------------------------

    @Test void lnd_futureHplCeiling_exposedAsBusinessFacts_rejectedWithAStableCode() {
        LocalDate dob = LocalDate.of(1970, 6, 15);                      // retires 30-06-2028
        Employee e = employee("LC1", Gender.MALE, EmploymentCategory.REGULAR, LocalDate.of(2000, 1, 1), dob);
        LocalDate start = LocalDate.of(2028, 1, 7);                     // 8 days end on 14 Jan: return 15 Jan -> 5 completed months -> floor(25/3) = 8
        create(e, "LND", start, start.plusDays(7), details("medicalGrounds", true));
        var ok = leaveService.preview(new LeaveApplicationPreviewRequest(e.getId(), type("LND").getId(), start, start.plusDays(7), null, details("medicalGrounds", true)));
        assertThat(ok.valid()).isTrue();
        assertThat(ok.facts()).containsEntry("completedMonthsToSuperannuation", 5L).containsEntry("maxAdmissibleLnd", 8L).containsEntry("eligible", true);
        assertThat(ok.facts().get("superannuationDate")).isEqualTo(LocalDate.of(2028, 6, 30)); assertThat(ok.facts().get("returnFromLeaveDate")).isEqualTo(LocalDate.of(2028, 1, 15));
        var bad = leaveService.preview(new LeaveApplicationPreviewRequest(e.getId(), type("LND").getId(), start, start.plusDays(8), null, details("medicalGrounds", true)));
        assertThat(bad.valid()).isFalse(); assertThat(bad.reasonCode()).isEqualTo("LND_EXCEEDS_FUTURE_HPL_ACCRUAL");
        assertThat(bad.facts()).containsEntry("maxAdmissibleLnd", 8L).containsEntry("eligible", false);
        assertThat(bad.facts().values()).as("no internal identifiers").doesNotContain(e.getId());
        violates(() -> create(e, "LND", start, start.plusDays(8), details("medicalGrounds", true)), "LND_EXCEEDS_FUTURE_HPL_ACCRUAL");
        // DOB on the first: retirement a month earlier -> fewer months -> the same 8 days no longer fit (4 months -> 6)
        Employee first = employee("LC2", Gender.MALE, EmploymentCategory.REGULAR, LocalDate.of(2000, 1, 1), LocalDate.of(1970, 6, 1));
        violates(() -> create(first, "LND", start, start.plusDays(7), details("medicalGrounds", true)), "LND_EXCEEDS_FUTURE_HPL_ACCRUAL");
        create(first, "LND", start, start.plusDays(5), details("medicalGrounds", true));                                                  // 6 days
    }

    @Test void lnd_temporaryStaff_regularRecruitOnProbationWithOneYearService_specificIllness_neverContractual() {
        Employee temp = employee("LT1", Gender.MALE, EmploymentCategory.REGULAR, BASE.minusYears(1), BASE.minusYears(30)); temp.setStatus(EmployeeStatus.ON_PROBATION); employees.save(temp);
        Employee oneDayShort = employee("LT2", Gender.MALE, EmploymentCategory.REGULAR, BASE.minusYears(1).plusDays(1), BASE.minusYears(30)); oneDayShort.setStatus(EmployeeStatus.ON_PROBATION); employees.save(oneDayShort);
        violates(() -> create(temp, "LND", BASE, BASE.plusDays(29), details("medicalGrounds", true)), "LND_TEMPORARY_STAFF_ILLNESS_REQUIRED");
        violates(() -> create(temp, "LND", BASE, BASE.plusDays(29), details("medicalGrounds", true, "illness", "COMMON_COLD")), "LND_TEMPORARY_STAFF_ILLNESS_REQUIRED");
        Long id = create(temp, "LND", BASE, BASE.plusDays(29), details("medicalGrounds", true, "illness", "TUBERCULOSIS"));
        assertThat(load(id).getPolicySnapshot().get("warnings").toString()).contains("post is likely to last");
        violates(() -> create(oneDayShort, "LND", BASE, BASE.plusDays(29), details("medicalGrounds", true, "illness", "CANCER")), "LND_TEMPORARY_STAFF_SERVICE_INSUFFICIENT");
        Employee confirmed = employee("LT3", Gender.MALE, EmploymentCategory.REGULAR, BASE.minusYears(1), BASE.minusYears(30));                 // ACTIVE = permanent: no illness list applies
        assertThat(create(confirmed, "LND", BASE, BASE.plusDays(29), details("medicalGrounds", true))).isNotNull();
        Employee contractual = employee("LT4", Gender.MALE, EmploymentCategory.CONTRACTUAL, BASE.minusYears(2), BASE.minusYears(30));
        violates(() -> create(contractual, "LND", BASE, BASE.plusDays(29), details("medicalGrounds", true, "illness", "CANCER")), "LEAVE_NOT_APPLICABLE_TO_CATEGORY");
        Employee outsourced = employee("LT5", Gender.MALE, EmploymentCategory.OUTSOURCED, BASE.minusYears(2), BASE.minusYears(30));
        violates(() -> create(outsourced, "LND", BASE, BASE.plusDays(29), details("medicalGrounds", true, "illness", "CANCER")), "LEAVE_NOT_APPLICABLE_TO_CATEGORY");
    }

    @Test void lnd_liabilityIsSurfacedAtSeparation_neverErased_noSalaryTouched_hookPendingForRecovery() {
        Employee e = young("LS1", Gender.MALE);
        Long lnd = tx.execute(s -> { LeaveApplication a = new LeaveApplication(e, type("LND"), BASE, BASE.plusDays(9), calendarDays(BASE, BASE.plusDays(9)), "history");
            a.setStatus(LeaveApplicationStatus.APPROVED); return applications.saveAndFlush(a).getId(); });
        tx.executeWithoutResult(s -> liabilities.recordOnSanction(load(lnd)));
        var exit = exits.initiateExit(e.getId(), SeparationType.RESIGNATION, LocalDate.now().plusDays(30), "resignation");
        var rows = liabilities.recoveryRequirements(exit.getId());
        assertThat(rows).hasSize(1); assertThat(rows.get(0).get("status")).isEqualTo("PAYROLL_INTEGRATION_PENDING"); assertThat((BigDecimal) rows.get(0).get("outstanding_days")).isEqualByComparingTo("10");
        assertThat(jdbc.queryForObject("select status from leave_advance_liabilities where application_id = ?", String.class, lnd)).as("the liability is preserved").isEqualTo("OUTSTANDING");
        assertThat(liabilities.flagForSeparation(e.getId(), exit.getId())).as("idempotent").hasSize(1);
        assertThat(liabilities.recoveryRequirements(exit.getId())).hasSize(1);
        assertThat(count("select count(*) from leave_balances where employee_id = ?", e.getId())).as("no leave balance / salary mutation").isZero();
        assertThat(liabilities.outstanding(e.getId())).isEqualByComparingTo("10");
    }

    // ---- Educational Leave: 6.3(b) hard block ------------------------------------------------------------------------------------------------------

    private java.util.Map<String, Object> course() { return details("course", "M.Tech", "institution", "Test Institute", "connectedWithDuties", true); }

    @Test void educational_lessThanThreeYearsOfResidualService_isRejectedByTheBackend_exactlyThreeIsAllowed() {
        Employee e = employee("ED1", Gender.MALE, EmploymentCategory.REGULAR, LocalDate.of(2000, 1, 1), LocalDate.of(1970, 6, 15));      // retires 30-06-2028
        create(e, "EDUCATIONAL", LocalDate.of(2025, 1, 1), LocalDate.of(2025, 6, 30), course());                                       // course end + 3 years = 30-06-2028: allowed
        assertThatThrownBy(() -> create(e, "EDUCATIONAL", LocalDate.of(2025, 1, 2), LocalDate.of(2025, 7, 1), course()))
                .isInstanceOf(LeavePolicyService.PolicyViolation.class).hasMessageStartingWith("EDUCATIONAL_RESIDUAL_SERVICE_BELOW_3_YEARS:")
                .hasMessageContaining("Validation Failed: Applicant has less than 3 years of residual service prior to retirement at 58 years (Clause 6.3(b)).");
        create(e, "EDUCATIONAL", LocalDate.of(2023, 1, 1), LocalDate.of(2024, 12, 31), course());                                       // well over 3 years
        violates(() -> create(e, "EDUCATIONAL", LocalDate.of(2026, 1, 1), LocalDate.of(2026, 6, 30), course()), "EDUCATIONAL_RESIDUAL_SERVICE_BELOW_3_YEARS");
        Employee first = employee("ED2", Gender.MALE, EmploymentCategory.REGULAR, LocalDate.of(2000, 1, 1), LocalDate.of(1970, 6, 1));    // retires 31-05-2028
        create(first, "EDUCATIONAL", LocalDate.of(2025, 1, 1), LocalDate.of(2025, 5, 31), course());
        violates(() -> create(first, "EDUCATIONAL", LocalDate.of(2025, 1, 1), LocalDate.of(2025, 6, 1), course()), "EDUCATIONAL_RESIDUAL_SERVICE_BELOW_3_YEARS");   // the 15 June birthday would allow this
    }

    // ---- Sabbatical: no EL / HPL accrual ---------------------------------------------------------------------------------------------------------

    @Test void sabbatical_absenceEarnsNeitherElNorHpl_throughTheExistingAccrualReduction() {
        Employee e = employee("SB1", Gender.MALE, EmploymentCategory.REGULAR, LocalDate.of(2010, 1, 1), LocalDate.of(1995, 1, 1));
        LocalDate from = LocalDate.of(2043, 7, 1), to = LocalDate.of(2043, 9, 30);                  // 92 days of the 184-day half-year 2043-H2
        Long id = live(e, "SABBATICAL", from, to, details()); sanction(id);
        assertThat(load(id).getPayConsequence()).isEqualTo("UNPAID");
        assertThat(reductions.sabbaticalDays(e, LocalDate.of(2043, 7, 1), LocalDate.of(2043, 12, 31))).isEqualByComparingTo("92");
        assertThat(reductions.sabbaticalDays(e, LocalDate.of(2043, 1, 1), LocalDate.of(2043, 6, 30))).isZero();
        Employee other = young("SB2", Gender.MALE);
        assertThat(reductions.sabbaticalDays(other, LocalDate.of(2043, 7, 1), LocalDate.of(2043, 12, 31))).isZero();
        tx.executeWithoutResult(s -> { LeaveBalance b = new LeaveBalance(e, type("HPL"), 2044, BigDecimal.ZERO); b.setAuthorityState(LeaveAuthorityState.UNIFIED_ACTIVE); balances.saveAndFlush(b);
            LeaveBalance el = new LeaveBalance(e, type("EL"), 2044, BigDecimal.ZERO); el.setAuthorityState(LeaveAuthorityState.UNIFIED_ACTIVE); balances.saveAndFlush(el); });
        accrual.run(LocalDate.of(2044, 1, 1), null);
        // half of the half-year was spent on sabbatical: 92 / 184 of the full credit is not earned (HPL 10 -> 5, EL 15 -> 7.5)
        assertThat(jdbc.queryForObject("select net_credit from statutory_leave_accrual_results where employee_id = ? and leave_type_id = ?", BigDecimal.class, e.getId(), type("HPL").getId())).isEqualByComparingTo("5");
        assertThat(jdbc.queryForObject("select net_credit from statutory_leave_accrual_results where employee_id = ? and leave_type_id = ?", BigDecimal.class, e.getId(), type("EL").getId())).isEqualByComparingTo("7.5");
    }

    // ---- Casual Compensatory Leave: staff level -------------------------------------------------------------------------------------------------

    @Test void compensatory_isForNonExecutiveStaffOnly_cadreFromTheGradeScale_neverFromSalary() {
        LocalDate sat = BASE.plusDays(5);
        Employee exec = employee("CE1", Gender.MALE, EmploymentCategory.REGULAR, LocalDate.of(2010, 1, 1), LocalDate.of(1985, 1, 1));
        Designation execDesignation = new Designation("LP Exec " + seq); execDesignation.setGradeScale(gradeScales.findByScaleCode("E3").orElseThrow());
        exec.setDesignation(designations.save(execDesignation)); employees.save(exec);
        attendance(exec, sat, "WEEKOFF", 300);
        violates(() -> create(exec, "COMP_CL", sat.plusDays(3), sat.plusDays(3), details("workedDate", sat.toString())), "NOT_STAFF_LEVEL");
        Employee noScale = regular("CE2", Gender.MALE); attendance(noScale, sat, "WEEKOFF", 300);
        violates(() -> create(noScale, "COMP_CL", sat.plusDays(3), sat.plusDays(3), details("workedDate", sat.toString())), "CADRE_NOT_DETERMINABLE");
        Employee staff = staff("CE3", Gender.MALE); attendance(staff, sat, "WEEKOFF", 300);
        assertThat(create(staff, "COMP_CL", sat.plusDays(3), sat.plusDays(3), details("workedDate", sat.toString()))).isNotNull();
        var view = policy.eligibility(exec, LocalDate.now(LeavePolicyService.IST)).stream().filter(c -> c.code().equals("COMP_CL")).findFirst().orElseThrow();
        assertThat(view.applicable()).isFalse(); assertThat(view.reasonCode()).isEqualTo("NOT_STAFF_LEVEL");
    }

    // ---- authority: the supplementary categories consume the established resolver ------------------------------------------------------------------

    @Test void supplementaryCategories_allRouteThroughTheExistingSanctionResolver_noBypass_noCategorySpecificMatrix() {
        Employee hr = regular("AU0", Gender.FEMALE);
        Employee male = young("AU1", Gender.MALE), female = young("AU2", Gender.FEMALE);
        Long kid = child(female, BASE.minusYears(3), FamilyRelationshipType.SON);
        LocalDate sat = BASE.plusDays(5); Employee staff = staff("AU3", Gender.MALE); attendance(staff, sat, "WEEKOFF", 300);
        Employee senior = employee("AU4", Gender.MALE, EmploymentCategory.REGULAR, BASE.minusYears(10), BASE.minusYears(45));
        Employee contractual = employee("AU5", Gender.MALE, EmploymentCategory.CONTRACTUAL, BASE.minusYears(1), BASE.minusYears(30));
        Employee outsourced = employee("AU6", Gender.MALE, EmploymentCategory.OUTSOURCED, BASE.minusYears(1), BASE.minusYears(30));
        Employee eolEmployee = employee("AU7", Gender.MALE, EmploymentCategory.REGULAR, BASE.minusYears(8), LocalDate.of(2005, 1, 1));
        java.util.Map<String, Runnable> submits = new java.util.LinkedHashMap<>();
        submits.put("LND", () -> { Long id = create(male, "LND", BASE, BASE.plusDays(9), details("medicalGrounds", true)); evidence(id, male, "MEDICAL_CERTIFICATE", hr); submit(id); });
        submits.put("SABBATICAL", () -> submit(create(senior, "SABBATICAL", BASE, BASE.plusDays(99), details())));
        submits.put("CONTRACT_STATUTORY", () -> submit(create(contractual, "CONTRACT_STATUTORY", BASE, BASE.plusDays(2), details())));
        submits.put("OUTSOURCED_LEAVE", () -> submit(create(outsourced, "OUTSOURCED_LEAVE", BASE, BASE.plusDays(1), details())));
        submits.put("SCL", () -> submit(create(male, "SCL", BASE.plusDays(20), BASE.plusDays(20), details("ground", "OTHER_PURPOSES"))));
        submits.put("PATERNITY", () -> submit(create(male, "PATERNITY", BASE.plusDays(40), BASE.plusDays(44), details("deliveryDate", BASE.plusDays(40).toString()))));
        submits.put("CCL", () -> submit(create(female, "CCL", BASE.plusDays(60), BASE.plusDays(74), details("childDependentId", kid))));
        submits.put("COMP_CL", () -> submit(create(staff, "COMP_CL", sat.plusDays(3), sat.plusDays(3), details("workedDate", sat.toString()))));
        submits.put("EOL", () -> submit(create(eolEmployee, "EOL", BASE, BASE.plusDays(9), details("purpose", "APPLIED_IN_WRITING"))));
        for (var entry : submits.entrySet()) {
            Mockito.clearInvocations(routeMock);
            entry.getValue().run();
            verify(routeMock, times(1)).snapshot(any(LeaveApplication.class));
        }
        // the only category-specific authority is a ROLE handed to the same resolver (policy 4.2.5(b): EOL is sanctioned by the CMD); every other category has none
        assertThat(count("select count(*) from leave_applications a join leave_types t on t.id = a.leave_type_id where a.employee_id in (?, ?, ?) and t.code in ('LND','SABBATICAL','CONTRACT_STATUTORY') and a.policy_snapshot ->> 'authorityRoleCode' is not null",
                male.getId(), senior.getId(), contractual.getId())).isZero();
        assertThat(hr).isNotNull();
    }
}
