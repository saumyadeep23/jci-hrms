package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.IncompatibleLeaveCombinationException;
import in.gov.jci.hrms.exception.InsufficientLeaveBalanceException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.access.AccessDeniedException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Special Casual, Casual Compensatory, contractual / outsourced / casual employees' leave, medical leave, Union leave, foreign visits, the CL / EL accepted-category corrections, pay consequences and eligibility (JCI Leave Policy). */
@SpringBootTest
class LeavePolicyOtherCategoriesIT extends LeavePolicyFixture {
    @Autowired AlmsReportService alms;

    private static void violates(Runnable r, String code) { assertThatThrownBy(r::run).isInstanceOf(LeavePolicyService.PolicyViolation.class).hasMessageStartingWith(code + ":"); }

    private in.gov.jci.hrms.dto.LeaveApplicationResponse response(Long id) { return tx.execute(s -> in.gov.jci.hrms.dto.LeaveApplicationResponse.from(load(id))); }

    private Employee of(String prefix, EmploymentCategory category, LocalDate joining) { return employee(prefix, Gender.FEMALE, category, joining, BASE.minusYears(35)); }

    // ---- Special Casual Leave / CL / combinations ---------------------------------------------------------------------------------------------------

    @Test void scl_needsAListedGround_isNonDebit_paid_andMayBeCombinedWithCl() {
        Employee e = regular("SCA", Gender.MALE); Employee hr = regular("SCH", Gender.FEMALE);
        violates(() -> create(e, "SCL", BASE, BASE.plusDays(1), details()), "SCL_GROUND_REQUIRED");
        violates(() -> create(e, "SCL", BASE, BASE.plusDays(1), details("ground", "NOT_A_LISTED_GROUND")), "SCL_GROUND_REQUIRED");
        Long scl = create(e, "SCL", BASE, BASE.plusDays(1), details("ground", "SPORTS_EVENTS", "representationLevel", "NATIONAL"));
        assertThat(load(scl).getAccountingMode()).isEqualTo("NON_DEBIT"); assertThat(load(scl).getPayConsequence()).as("CONFIRMED: full pay / on duty").isEqualTo("PAID");
        submit(scl); sanction(scl);
        assertThat(count("select count(*) from leave_balances where employee_id=?", e.getId())).as("no fake balance").isZero();
        balance(e, "CL", 2041, "8");
        assertThat(create(e, "CL", BASE.plusDays(2), BASE.plusDays(2), details())).as("CL may be combined with Special Casual Leave").isNotNull();
    }

    @Test void cl_isNotCombinedWithAnyOtherKindOfLeave_maxFiveDaysUnlessSpecialCircumstances_regularEmployeesOnly() {
        Employee e = regular("CLA", Gender.MALE); balance(e, "CL", 2041, "8"); balance(e, "EL", 2041, "30");
        Long el = create(e, "EL", BASE, BASE.plusDays(4), details()); submit(el); sanction(el);
        assertThatThrownBy(() -> create(e, "CL", BASE.plusDays(5), BASE.plusDays(5), details())).isInstanceOf(IncompatibleLeaveCombinationException.class);
        // 4.2.1(v): five days at a time; the sixth day needs special circumstances
        Employee f = regular("CLB", Gender.MALE);
        create(f, "CL", BASE.plusDays(7), BASE.plusDays(11), details());                                                             // Mon-Fri = 5 working days
        violates(() -> create(f, "CL", BASE.plusDays(7), BASE.plusDays(14), details()), "SPELL_EXCEEDS_MAXIMUM");                     // Mon-Mon = 6
        Long exceptional = create(f, "CL", BASE.plusDays(7), BASE.plusDays(14), details("specialCircumstances", "Family bereavement"));
        assertThat(load(exceptional).getPolicySnapshot().get("warnings").toString()).contains("special circumstances");
        // Policy 10 / 11 / 13: CL is not applicable to contractual, outsourced or casual employees
        for (EmploymentCategory c : List.of(EmploymentCategory.CONTRACTUAL, EmploymentCategory.OUTSOURCED, EmploymentCategory.CASUAL)) {
            Employee x = of("C" + c.name().substring(0, 2), c, BASE.minusYears(2));
            violates(() -> create(x, "CL", BASE, BASE, details()), "LEAVE_NOT_APPLICABLE_TO_CATEGORY");
        }
        // an unclassified legacy employee keeps the accepted behaviour
        Employee legacy = employee("CLL", Gender.MALE, null, LocalDate.of(2010, 1, 1), LocalDate.of(1985, 1, 1));
        assertThat(create(legacy, "CL", BASE, BASE, details())).isNotNull();
    }

    @Test void el_upTo180DaysAtATime_300DaysWhenPreparatoryToRetirement() {
        Employee e = regular("ELA", Gender.MALE);
        assertThatThrownBy(() -> create(e, "EL", BASE, BASE.plusDays(180), details())).hasMessageContaining("EL_EXTENDED_SPELL_REQUIRES_AUTHORISED_EXCEPTION");   // 181
        create(e, "EL", BASE, BASE.plusDays(179), details());                                                                             // 180
        create(e, "EL", BASE.plusYears(1), BASE.plusYears(1).plusDays(299), details("preparatoryToRetirement", true));                    // 300
        assertThatThrownBy(() -> create(e, "EL", BASE.plusYears(3), BASE.plusYears(3).plusDays(300), details("preparatoryToRetirement", true))).hasMessageContaining("EL_EXTENDED_SPELL");
    }

    // ---- Contractual employees ----------------------------------------------------------------------------------------------------------------------

    @Test void contractual_oneLeavePerCompletedMonth_carriedForward_advanceEnjoymentOnlyWhenAskedFor_reversedOnCancellation() {
        Employee e = of("COA", EmploymentCategory.CONTRACTUAL, BASE.minusMonths(3));                                                // 3 completed months at the start date
        Long three = create(e, "CONTRACT_LEAVE", BASE, BASE.plusDays(2), details()); submit(three);
        assertThat(balanceRow(e, "CONTRACT_LEAVE", 2041).getCreditedDays()).isEqualByComparingTo("3");
        assertThat(balanceRow(e, "CONTRACT_LEAVE", 2041).getReservedDays()).isEqualByComparingTo("3");
        Long more = create(e, "CONTRACT_LEAVE", BASE.plusDays(10), BASE.plusDays(11), details());
        assertThatThrownBy(() -> submit(more)).isInstanceOf(InsufficientLeaveBalanceException.class);                                 // nothing left, no advance requested
        Long advance = create(e, "CONTRACT_LEAVE", BASE.plusDays(10), BASE.plusDays(11), details("advanceEnjoyment", true));
        submit(advance);
        assertThat(balanceRow(e, "CONTRACT_LEAVE", 2041).getCreditedDays()).as("2 days of advance enjoyment booked").isEqualByComparingTo("5");
        assertThat(load(advance).getPolicySnapshot()).containsKey("advanceEnjoymentDays");
        leaveService.cancel(advance);
        assertThat(balanceRow(e, "CONTRACT_LEAVE", 2041).getCreditedDays()).as("the advance credit is reversed with the cancellation").isEqualByComparingTo("3");
        sanction(three);
        assertThat(balanceRow(e, "CONTRACT_LEAVE", 2041).getUsedDays()).isEqualByComparingTo("3");
        // unutilised / consumed leave carries across years: next year's row = cumulative months - what was consumed before
        Long next = create(e, "CONTRACT_LEAVE", BASE.plusYears(1), BASE.plusYears(1), details()); submit(next);
        assertThat(balanceRow(e, "CONTRACT_LEAVE", 2042).getCreditedDays()).isEqualByComparingTo("12");                                // 15 months - 3 consumed
    }

    @Test void contractual_otherStatutoryLeaveNeedsPersonnelFindingAndAnUnconfirmedAuthorityFailsClosed_medicalLeaveNeedsAnRmpCertificate() {
        Employee e = of("COB", EmploymentCategory.CONTRACTUAL, BASE.minusYears(1));
        Long statutory = create(e, "CONTRACT_STATUTORY", BASE, BASE.plusDays(4), details());
        submit(statutory);                                                                                                             // existing sanction matrix: no separate authority
        assertThat(load(statutory).getPolicySnapshot().get("authorityRoleCode")).isNull();
        violates(() -> sanction(statutory), "PERSONNEL_CLEARANCE_REQUIRED");                                                          // Head-Personnel finding first
        Employee hr = regular("COH", Gender.MALE);
        Long medical = create(e, "MEDICAL", BASE.plusDays(20), BASE.plusDays(22), details());
        violates(() -> submit(medical), "EVIDENCE_REQUIRED");                                                                          // valid RMP certificate
        evidence(medical, e, "RMP_CERTIFICATE", hr); submit(medical); sanction(medical);
        assertThat(balanceRow(e, "MEDICAL", 2041).getUsedDays()).isEqualByComparingTo("3");
        Long tooMany = create(e, "MEDICAL", BASE.plusDays(40), BASE.plusDays(47), details());                                          // 8 more days: 3 + 8 = 11 > 10 in the year
        evidence(tooMany, e, "RMP_CERTIFICATE", hr);
        assertThatThrownBy(() -> submit(tooMany)).isInstanceOf(InsufficientLeaveBalanceException.class);
    }

    @Test void medicalLeave_isForContractualOutsourcedAndCasualOnly_tenDaysAYear_regularEmployeesHaveHpl() {
        Employee regular = regular("MEA", Gender.MALE);
        violates(() -> create(regular, "MEDICAL", BASE, BASE.plusDays(1), details()), "LEAVE_NOT_APPLICABLE_TO_CATEGORY");
        Employee out = of("MEB", EmploymentCategory.OUTSOURCED, BASE.minusYears(1));
        Long ten = create(out, "MEDICAL", BASE, BASE.plusDays(9), details()); submit(ten);                                             // 10 days: no certificate is stated for outsourced
        assertThat(balanceRow(out, "MEDICAL", 2041).getReservedDays()).isEqualByComparingTo("10");
        Long eleventh = create(out, "MEDICAL", BASE.plusDays(60), BASE.plusDays(60), details());
        assertThatThrownBy(() -> submit(eleventh)).isInstanceOf(InsufficientLeaveBalanceException.class);
        Employee casual = of("MEC", EmploymentCategory.CASUAL, BASE.minusYears(1));
        Long c = create(casual, "MEDICAL", BASE, BASE.plusDays(9), details()); submit(c);
        assertThat(balanceRow(casual, "MEDICAL", 2041).getCreditedDays()).isEqualByComparingTo("10");
    }

    // ---- Outsourced and casual employees ------------------------------------------------------------------------------------------------------------

    @Test void outsourced_tenDaysAYear_notMoreThanThreeDaysAtAStretch() {
        Employee e = of("OUA", EmploymentCategory.OUTSOURCED, BASE.minusYears(1));
        violates(() -> create(e, "OUTSOURCED_LEAVE", BASE, BASE.plusDays(3), details()), "SPELL_EXCEEDS_MAXIMUM");                     // 4 days
        live(e, "OUTSOURCED_LEAVE", BASE, BASE.plusDays(2), details()); live(e, "OUTSOURCED_LEAVE", BASE.plusDays(10), BASE.plusDays(12), details()); live(e, "OUTSOURCED_LEAVE", BASE.plusDays(20), BASE.plusDays(22), details());
        assertThat(balanceRow(e, "OUTSOURCED_LEAVE", 2041).getReservedDays()).isEqualByComparingTo("9");
        Long two = create(e, "OUTSOURCED_LEAVE", BASE.plusDays(30), BASE.plusDays(31), details());
        assertThatThrownBy(() -> submit(two)).isInstanceOf(InsufficientLeaveBalanceException.class);                                    // 9 + 2 = 11 > 10
        live(e, "OUTSOURCED_LEAVE", BASE.plusDays(30), BASE.plusDays(30), details());                                                   // the 10th day
        violates(() -> create(regular("OUR", Gender.MALE), "OUTSOURCED_LEAVE", BASE, BASE, details()), "LEAVE_NOT_APPLICABLE_TO_CATEGORY");
    }

    @Test void casualEmployee_sixteenDaysAYear() {
        Employee e = of("CAA", EmploymentCategory.CASUAL, BASE.minusYears(1));
        Long sixteen = create(e, "CASUAL_EMP_LEAVE", BASE, BASE.plusDays(15), details()); submit(sixteen); sanction(sixteen);
        assertThat(balanceRow(e, "CASUAL_EMP_LEAVE", 2041).getUsedDays()).isEqualByComparingTo("16");
        Long seventeenth = create(e, "CASUAL_EMP_LEAVE", BASE.plusDays(30), BASE.plusDays(30), details());
        assertThatThrownBy(() -> submit(seventeenth)).isInstanceOf(InsufficientLeaveBalanceException.class);
    }

    // ---- Casual Compensatory Leave -------------------------------------------------------------------------------------------------------------------

    @Test void compensatory_workedFourHoursOnAWeeklyOff_withinOneMonth_oneLeavePerWorkedDate_sevenDaysAYear() {
        Employee e = staff("CMA", Gender.MALE);
        LocalDate sat = BASE.plusDays(5);                                                                                                 // a Saturday
        attendance(e, sat, "WEEKOFF", 240);
        Long ok = create(e, "COMP_CL", sat.plusDays(3), sat.plusDays(3), details("workedDate", sat.toString()));
        assertThat(load(ok).getAccountingMode()).isEqualTo("NON_DEBIT"); assertThat(load(ok).getPayConsequence()).isEqualTo("PAID");
        LocalDate short239 = BASE.plusDays(12); attendance(e, short239, "WEEKOFF", 239);
        violates(() -> create(e, "COMP_CL", short239.plusDays(2), short239.plusDays(2), details("workedDate", short239.toString())), "COMPENSATORY_WORK_NOT_RECORDED");
        violates(() -> create(e, "COMP_CL", BASE.plusDays(40), BASE.plusDays(40), details("workedDate", BASE.plusDays(40).toString())), "COMPENSATORY_WORK_NOT_RECORDED");   // nothing recorded
        violates(() -> create(e, "COMP_CL", sat.plusMonths(1).plusDays(1), sat.plusMonths(1).plusDays(1), details("workedDate", sat.toString())), "OUTSIDE_EVENT_WINDOW");   // one month + 1 day
        create(e, "COMP_CL", sat.plusMonths(1), sat.plusMonths(1), details("workedDate", sat.toString()));                               // exactly one month: allowed (draft)
        live(e, "COMP_CL", sat.plusDays(3), sat.plusDays(3), details("workedDate", sat.toString()));                                      // pending: the worked date is now used
        violates(() -> create(e, "COMP_CL", sat.plusDays(4), sat.plusDays(4), details("workedDate", sat.toString())), "WORKED_DATE_ALREADY_COMPENSATED");
        // seven days in a year
        for (int i = 1; i <= 6; i++) { LocalDate w = sat.plusDays(14L * i); attendance(e, w, "HOLIDAY", 300); live(e, "COMP_CL", w.plusDays(1), w.plusDays(1), details("workedDate", w.toString())); }
        LocalDate eighth = sat.plusDays(14L * 7); attendance(e, eighth, "HOLIDAY", 300);
        violates(() -> create(e, "COMP_CL", eighth.plusDays(1), eighth.plusDays(1), details("workedDate", eighth.toString())), "ANNUAL_LIMIT_EXCEEDED");
        violates(() -> create(of("CMB", EmploymentCategory.CASUAL, BASE.minusYears(1)), "COMP_CL", sat.plusDays(3), sat.plusDays(3), details("workedDate", sat.toString())), "LEAVE_NOT_APPLICABLE_TO_CATEGORY");
    }

    // ---- Union leave / pay consequences / Payroll contract --------------------------------------------------------------------------------------------

    @Test void unionLeave_isOmittedForNow_notAvailableForNewApplications_historyAndConfigurationRemain() {
        Employee e = regular("UNA", Gender.MALE);
        violates(() -> create(e, "UNION", BASE, BASE.plusDays(1), details()), "LEAVE_TYPE_NOT_AVAILABLE");
        assertThat(type("UNION").isActive()).isFalse();
        assertThat(count("select count(*) from leave_types where code = 'UNION' and deleted_at is null")).as("configuration is kept").isEqualTo(1);
        assertThat(count("select count(*) from leave_category_rules r join leave_types t on t.id = r.leave_type_id where t.code = 'UNION'")).as("rule kept, retired").isGreaterThan(0);
        // a historical UNION application stays readable
        Long history = tx.execute(s -> { LeaveApplication a = new LeaveApplication(e, type("UNION"), BASE.minusYears(1), BASE.minusYears(1), BigDecimal.ONE, "history"); a.setStatus(LeaveApplicationStatus.APPROVED); return applications.saveAndFlush(a).getId(); });
        assertThat(response(history).leaveTypeCode()).isEqualTo("UNION");
        assertThat(policy.eligibility(e, LocalDate.now(LeavePolicyService.IST)).stream().map(LeavePolicyService.CategoryView::code)).doesNotContain("UNION");
    }

    @Test void payConsequences_hplIsHalfPay_elIsPaid_eolIsUnpaidAndBecomesLossOfPayDaysInThePayrollFeed() {
        Employee e = regular("PCA", Gender.MALE);
        balance(e, "HPL", 2041, "20"); balance(e, "EL", 2041, "30");
        Long hpl = create(e, "HPL", BASE, BASE.plusDays(3), details()); Long el = create(e, "EL", BASE.plusDays(10), BASE.plusDays(12), details());
        assertThat(load(hpl).getPayConsequence()).isEqualTo("HALF_PAY"); assertThat(load(el).getPayConsequence()).isEqualTo("PAID");
        assertThat(response(hpl).payrollIntegrationPending()).as("Payroll does not yet consume HALF_PAY").isTrue();
        Employee u = joinedEmployee("PCB");
        Long eol = create(u, "EOL", BASE, BASE.plusDays(9), details("purpose", "APPLIED_IN_WRITING")); submit(eol); sanction(eol);
        var row = alms.generatePayrollFeed(BASE, BASE.plusDays(29), null).stream().filter(r -> r.employeeCode().equals(u.getEmployeeCode())).findFirst().orElseThrow();
        assertThat(row.lwpDays()).as("10 unpaid EOL days are published as loss-of-pay days").isEqualByComparingTo("10");
        assertThat(row.payableDays()).isEqualByComparingTo("20");
        leaveService.cancel(eol);
        var after = alms.generatePayrollFeed(BASE, BASE.plusDays(29), null).stream().filter(r -> r.employeeCode().equals(u.getEmployeeCode())).findFirst().orElseThrow();
        assertThat(after.lwpDays()).as("cancellation restores the attendance / pay consequence").isEqualByComparingTo("0");
    }
    private Employee joinedEmployee(String prefix) { return employee(prefix, Gender.MALE, EmploymentCategory.REGULAR, BASE.minusYears(9), BASE.minusYears(40)); }

    // ---- Foreign visit (private visit abroad) -------------------------------------------------------------------------------------------------------

    private java.util.Map<String, Object> abroad(Object... extra) {
        java.util.Map<String, Object> m = details("ground", "OTHER_PURPOSES", "abroadVisit", true, "destinationCountry", "Nepal", "noCorporationExpenditure", true, "noForeignFinancialHelp", true,
                "noForeignHospitalityFcra", true, "undertakingNoForeignAssignment", true, "undertakingReturnOnExpiry", true);
        for (int i = 0; i < extra.length; i += 2) m.put((String) extra[i], extra[i + 1]); return m;
    }

    @Test void abroadVisit_needsAllDeclarations_noPendingProceedings_personnelClearanceBeforeSanction_cmdAuthority() {
        Employee e = regular("ABA", Gender.MALE); Employee hr = regular("ABH", Gender.FEMALE);
        violates(() -> create(e, "SCL", BASE, BASE.plusDays(4), abroad("noForeignFinancialHelp", false)), "ABROAD_DECLARATION_REQUIRED");
        violates(() -> create(e, "SCL", BASE, BASE.plusDays(4), abroad("destinationCountry", " ")), "ABROAD_DESTINATION_REQUIRED");
        Long id = create(e, "SCL", BASE, BASE.plusDays(4), abroad());
        LeaveApplication a = load(id);
        assertThat(a.isAbroadVisit()).isTrue(); assertThat(a.getPolicySnapshot()).containsEntry("authorityRoleCode", "MANAGING_DIRECTOR").containsEntry("requiresPersonnelClearance", true);
        submit(id);
        violates(() -> sanction(id), "PERSONNEL_CLEARANCE_REQUIRED");
        assertThatThrownBy(() -> workflow.recordPersonnelClearance(id, "self clearance", e.getId())).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> workflow.recordPersonnelClearance(id, " ", hr.getId())).hasMessageContaining("REMARKS_REQUIRED");
        workflow.recordPersonnelClearance(id, "No vigilance case pending; undertakings on file", hr.getId());
        assertThatThrownBy(() -> workflow.recordPersonnelClearance(id, "again", hr.getId())).hasMessageContaining("CLEARANCE_ALREADY_RECORDED");
        sanction(id);
        assertThat(load(id).getStatus()).isEqualTo(LeaveApplicationStatus.APPROVED);
        assertThat(jdbc.queryForObject("select ab.employee_code from leave_application_actions a join employees ab on ab.id = a.action_by where a.application_id=? and a.action_type='PERSONNEL_CLEARANCE'", String.class, id)).isEqualTo(hr.getEmployeeCode());
        Employee pending = regular("ABP", Gender.MALE);
        jdbc.update("insert into disciplinary_cases (case_number, employee_id, case_type, status) values (?, ?, 'VIGILANCE', 'CHARGE_SHEET_ISSUED')", "LPV-" + seq, pending.getId());
        violates(() -> create(pending, "SCL", BASE, BASE.plusDays(4), abroad()), "ABROAD_VISIT_PROCEEDINGS_PENDING");
    }

    // ---- BOLA / RBAC at service level, policy immutability, eligibility ------------------------------------------------------------------------------

    @Test void evidenceAndClearance_anotherEmployeeCannotTouchTheApplication_orAttachSomeoneElsesDocument() {
        Employee owner = regular("BOA", Gender.MALE), other = regular("BOB", Gender.MALE);
        Long id = create(owner, "PATERNITY", BASE, BASE.plusDays(4), details("deliveryDate", BASE.toString()));
        assertThatThrownBy(() -> workflow.attachEvidence(id, "BIRTH_CERTIFICATE", document(other), other.getId())).isInstanceOf(AccessDeniedException.class);           // not the applicant
        assertThatThrownBy(() -> workflow.attachEvidence(id, "BIRTH_CERTIFICATE", document(other), owner.getId())).isInstanceOf(AccessDeniedException.class);           // not the applicant's document
        assertThatThrownBy(() -> workflow.attachEvidence(id, "NOT_A_TYPE", document(owner), owner.getId())).hasMessageContaining("EVIDENCE_TYPE_NOT_APPLICABLE");
        assertThatThrownBy(() -> workflow.recordResumption(id, BASE.plusDays(10), other.getId())).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> workflow.recordPersonnelClearance(id, "x", other.getId())).hasMessageContaining("PERSONNEL_CLEARANCE_NOT_APPLICABLE");
        var ev = workflow.attachEvidence(id, "BIRTH_CERTIFICATE", document(owner), owner.getId());
        assertThat(workflow.attachEvidence(id, "BIRTH_CERTIFICATE", ev.documentId(), owner.getId()).id()).as("attaching the same document again is idempotent").isEqualTo(ev.id());
        assertThat(count("select count(*) from leave_application_evidence where application_id=?", id)).isEqualTo(1);
    }

    @Test void aLaterPolicyChangeNeverReinterpretsAnApplicationThatWasAlreadyCreated_theSnapshotRuleGoverns() {
        Employee father = regular("PSA", Gender.MALE);
        Long existing = create(father, "PATERNITY", BASE, BASE.plusDays(14), details("deliveryDate", BASE.toString()));                    // 15 days under version 1
        Long v1 = load(existing).getPolicyRuleId();
        Long v2 = jdbc.queryForObject("insert into leave_category_rules (leave_type_id, employment_category, version, effective_from, gender_required, max_children_before_event, max_spell_days, event_date_field, "
                + "window_before_event_days, window_after_event_months, accounting_mode, pay_consequence, source_clause) select leave_type_id, employment_category, 2, effective_from, gender_required, max_children_before_event, 10, event_date_field, "
                + "window_before_event_days, window_after_event_months, accounting_mode, pay_consequence, 'test version 2' from leave_category_rules where id = ? returning id", Long.class, v1);
        try {
            submit(existing);                                                                                                              // still valid: it is judged by the rule it was created under
            assertThat(load(existing).getPolicyRuleId()).isEqualTo(v1);
            violates(() -> create(regular("PSB", Gender.MALE), "PATERNITY", BASE, BASE.plusDays(14), details("deliveryDate", BASE.toString())), "SPELL_EXCEEDS_MAXIMUM");   // a NEW application meets version 2
        } finally { jdbc.update("update leave_category_rules set status = 'RETIRED' where id = ?", v2); }
    }

    @Test void eligibility_isDecidedByTheBackendFromPimsFacts_genderCategoryServiceAge() {
        Employee mother = regular("ELM", Gender.FEMALE), father = regular("ELF", Gender.MALE), contract = of("ELC", EmploymentCategory.CONTRACTUAL, BASE.minusMonths(2));
        LocalDate today = LocalDate.now(LeavePolicyService.IST);
        var m = policy.eligibility(mother, today).stream().collect(java.util.stream.Collectors.toMap(LeavePolicyService.CategoryView::code, v -> v));
        var f = policy.eligibility(father, today).stream().collect(java.util.stream.Collectors.toMap(LeavePolicyService.CategoryView::code, v -> v));
        assertThat(m.get("MATERNITY").applicable()).isTrue(); assertThat(m.get("PATERNITY").applicable()).isFalse(); assertThat(m.get("PATERNITY").reasonCode()).isEqualTo("GENDER_NOT_ELIGIBLE");
        assertThat(f.get("PATERNITY").applicable()).isTrue(); assertThat(f.get("MATERNITY").applicable()).isFalse(); assertThat(f.get("CCL").applicable()).isFalse();
        assertThat(m.get("CCL").applicable()).isTrue(); assertThat(m.get("CCL").limits()).contains("min 15 days per spell").contains("max 3 spells per year");
        assertThat(m.get("EOL").payConsequence()).isEqualTo("UNPAID"); assertThat(m.get("LND").authorityConfirmed()).isTrue();
        assertThat(m.get("EDUCATIONAL").fields()).extracting(LeavePolicyService.Field::key).contains("course", "institution");
        assertThat(m.get("SCL").fields().get(0).options()).hasSize(11);
        var c = policy.eligibility(contract, today).stream().collect(java.util.stream.Collectors.toMap(LeavePolicyService.CategoryView::code, v -> v));
        assertThat(c.get("CL").applicable()).isFalse(); assertThat(c.get("CL").reasonCode()).isEqualTo("LEAVE_NOT_APPLICABLE_TO_CATEGORY");
        assertThat(c.get("CONTRACT_LEAVE").applicable()).isTrue(); assertThat(c.get("CONTRACT_LEAVE").entitlement()).contains("per completed month");
        assertThat(c.get("MEDICAL").applicable()).isTrue(); assertThat(c.get("MATERNITY").applicable()).isFalse();
        assertThat(m.get("SABBATICAL").applicable()).as("regular, joined 2010, born 1985").isTrue();
        Employee newJoiner = employee("ELN", Gender.MALE, EmploymentCategory.REGULAR, today.minusYears(2), today.minusYears(30));
        var n = policy.eligibility(newJoiner, today).stream().collect(java.util.stream.Collectors.toMap(LeavePolicyService.CategoryView::code, v -> v));
        assertThat(n.get("SABBATICAL").applicable()).isFalse(); assertThat(n.get("SABBATICAL").reasonCode()).isEqualTo("INSUFFICIENT_SERVICE");
    }
}
