package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.IncompatibleLeaveCombinationException;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Paternity, Maternity (incl. miscarriage), Child Care and Child Adoption Leave (JCI Leave Policy 4.2.4) against the real DB and the real leave workflow. */
@SpringBootTest
class LeavePolicyFamilyLeaveIT extends LeavePolicyFixture {
    private static final LocalDate DELIVERY = BASE.plusDays(60);

    private static void violates(Runnable r, String code) {
        assertThatThrownBy(r::run).isInstanceOf(LeavePolicyService.PolicyViolation.class).hasMessageStartingWith(code + ":");
    }

    // ---- Paternity -------------------------------------------------------------------------------------------------------------------------------

    @Test void paternity_maleWithAtMostOnePriorChild_15DaysBoundary_nonDebit_paid_policySnapshotted() {
        Employee father = regular("PAT", Gender.MALE); child(father, DELIVERY.minusYears(4), FamilyRelationshipType.SON);
        Long ok = create(father, "PATERNITY", DELIVERY, DELIVERY.plusDays(14), details("deliveryDate", DELIVERY.toString()));          // exactly 15 days
        LeaveApplication a = load(ok);
        assertThat(a.getAccountingMode()).isEqualTo("NON_DEBIT"); assertThat(a.getPayConsequence()).isEqualTo("PAID"); assertThat(a.getPolicyRuleId()).isNotNull();
        assertThat(a.getPolicySnapshot()).containsEntry("sourceClause", "Policy 4.2.4(a) Paternity Leave, pp.4-5");
        violates(() -> create(father, "PATERNITY", DELIVERY.plusDays(20), DELIVERY.plusDays(35), details("deliveryDate", DELIVERY.toString())), "SPELL_EXCEEDS_MAXIMUM");   // 16 days
    }

    @Test void paternity_femaleAndNonMaleAreRejected_thirdChildRejected() {
        Employee mother = regular("PAM", Gender.FEMALE);
        violates(() -> create(mother, "PATERNITY", DELIVERY, DELIVERY.plusDays(5), details("deliveryDate", DELIVERY.toString())), "GENDER_NOT_ELIGIBLE");
        Employee father = regular("PAF", Gender.MALE); child(father, DELIVERY.minusYears(6), FamilyRelationshipType.SON); child(father, DELIVERY.minusYears(2), FamilyRelationshipType.DAUGHTER);
        violates(() -> create(father, "PATERNITY", DELIVERY, DELIVERY.plusDays(5), details("deliveryDate", DELIVERY.toString())), "CHILDREN_LIMIT_EXCEEDED");
    }

    @Test void paternity_windowIs15DaysBeforeToSixMonthsAfterDelivery_boundaries() {
        Employee father = regular("PAW", Gender.MALE);
        create(father, "PATERNITY", DELIVERY.minusDays(15), DELIVERY.minusDays(10), details("deliveryDate", DELIVERY.toString()));                       // exactly 15 days before
        Employee f2 = regular("PAX", Gender.MALE);
        violates(() -> create(f2, "PATERNITY", DELIVERY.minusDays(16), DELIVERY.minusDays(10), details("deliveryDate", DELIVERY.toString())), "OUTSIDE_EVENT_WINDOW");
        Employee f3 = regular("PAY", Gender.MALE);
        create(f3, "PATERNITY", DELIVERY.plusMonths(6).minusDays(4), DELIVERY.plusMonths(6), details("deliveryDate", DELIVERY.toString()));           // ends exactly six months after
        Employee f4 = regular("PAZ", Gender.MALE);
        violates(() -> create(f4, "PATERNITY", DELIVERY.plusMonths(6).minusDays(3), DELIVERY.plusMonths(6).plusDays(1), details("deliveryDate", DELIVERY.toString())), "OUTSIDE_EVENT_WINDOW");
        violates(() -> create(f4, "PATERNITY", DELIVERY, DELIVERY.plusDays(3), details()), "EVENT_DATE_REQUIRED");
    }

    @Test void paternity_birthCertificateMandatoryBeforeSanction_verifiedBySomeoneElse_noBalanceMutation_singleSanction() {
        Employee father = regular("PAC", Gender.MALE); Employee hr = regular("PAH", Gender.FEMALE);
        Long id = create(father, "PATERNITY", DELIVERY, DELIVERY.plusDays(14), details("deliveryDate", DELIVERY.toString()));
        submit(id);                                                                              // the certificate is a condition of the grant (sanction), not of submission
        violates(() -> sanction(id), "EVIDENCE_REQUIRED");
        var ev = workflow.attachEvidence(id, "BIRTH_CERTIFICATE", document(father), father.getId());
        violates(() -> sanction(id), "EVIDENCE_NOT_VERIFIED");
        assertThatThrownBy(() -> workflow.verifyEvidence(id, ev.id(), true, "self", father.getId())).hasMessageContaining("SELF_VERIFICATION_FORBIDDEN");
        workflow.verifyEvidence(id, ev.id(), true, "seen the original", hr.getId());
        sanction(id);
        assertThat(load(id).getStatus()).isEqualTo(LeaveApplicationStatus.APPROVED);
        assertThat(count("select count(*) from leave_balances where employee_id=?", father.getId())).as("non-debit leave never manufactures a balance").isZero();
        assertThatThrownBy(() -> sanction(id)).as("a second sanction is impossible").isInstanceOf(RuntimeException.class);
        assertThat(count("select count(*) from leave_application_actions where application_id=? and action_type in ('EVIDENCE_ATTACHED','EVIDENCE_VERIFIED')", id)).isEqualTo(2);
        assertThat(jdbc.queryForObject("select ab.employee_code from leave_application_actions a join employees ab on ab.id = a.action_by where a.application_id=? and a.action_type='EVIDENCE_VERIFIED'", String.class, id))
                .as("audit actor is the authenticated verifier").isEqualTo(hr.getEmployeeCode());
    }

    // ---- Maternity ------------------------------------------------------------------------------------------------------------------------------

    @Test void maternity_26weeksBoundary_femaleOnly_documentAtSubmission_notCombinedWithCl_combinedWithEl() {
        Employee mother = regular("MAT", Gender.FEMALE); Employee hr = regular("MAH", Gender.MALE);
        LocalDate s = BASE;
        Long id = create(mother, "MATERNITY", s, s.plusDays(181), details());                            // 182 days = 26 weeks
        violates(() -> create(regular("MAU", Gender.FEMALE), "MATERNITY", s, s.plusDays(182), details()), "SPELL_EXCEEDS_MAXIMUM");   // 183
        violates(() -> submit(id), "EVIDENCE_REQUIRED");                                                 // specialist-doctor documents accompany the application
        evidence(id, mother, "SPECIALIST_CERTIFICATE", hr);
        submit(id); sanction(id);
        assertThat(load(id).getPayConsequence()).isEqualTo("PAID"); assertThat(load(id).getAccountingMode()).isEqualTo("NON_DEBIT");
        // CL may not be taken in continuation of maternity leave (policy: combinable with any leave except CL) - enforced from the CL side of the allow-list
        balance(mother, "CL", 2041, "8");
        assertThatThrownBy(() -> create(mother, "CL", s.plusDays(182), s.plusDays(182), details())).isInstanceOf(IncompatibleLeaveCombinationException.class);
        // any other leave may follow (EL: no rule for the combination)
        assertThat(create(mother, "EL", s.plusDays(182), s.plusDays(190), details())).isNotNull();
        violates(() -> create(regular("MAM", Gender.MALE), "MATERNITY", s, s.plusDays(10), details()), "GENDER_NOT_ELIGIBLE");
    }

    @Test void maternity_thirdChildRejected() {
        Employee mother = regular("MAC", Gender.FEMALE); child(mother, BASE.minusYears(8), FamilyRelationshipType.SON); child(mother, BASE.minusYears(3), FamilyRelationshipType.DAUGHTER);
        violates(() -> create(mother, "MATERNITY", BASE, BASE.plusDays(100), details()), "CHILDREN_LIMIT_EXCEEDED");
    }

    @Test void miscarriage_45DaysInEntireService_boundary_medicalCertificate() {
        Employee w = regular("MIS", Gender.FEMALE); Employee hr = regular("MIH", Gender.MALE);
        Long first = create(w, "MISCARRIAGE", BASE, BASE.plusDays(29), details());                       // 30 days
        evidence(first, w, "MEDICAL_CERTIFICATE", hr); submit(first); sanction(first);
        Long second = create(w, "MISCARRIAGE", BASE.plusDays(400), BASE.plusDays(414), details());        // 15 more = exactly 45
        evidence(second, w, "MEDICAL_CERTIFICATE", hr); submit(second);
        violates(() -> create(w, "MISCARRIAGE", BASE.plusDays(800), BASE.plusDays(800), details()), "CAREER_LIMIT_EXCEEDED");   // 46th day
        assertThat(load(first).getPayConsequence()).isEqualTo("PAID");
    }

    // ---- Child Care Leave -----------------------------------------------------------------------------------------------------------------------

    @Test void childCare_minimum15DaysSpell_childUnder18_atMostThreeSpellsPerYear_twoChildren() {
        Employee w = regular("CCA", Gender.FEMALE);
        Long kid = child(w, BASE.minusYears(10), FamilyRelationshipType.SON), old = child(w, BASE.minusYears(18), FamilyRelationshipType.DAUGHTER);
        violates(() -> create(w, "CCL", BASE, BASE.plusDays(13), details("childDependentId", kid)), "SPELL_BELOW_MINIMUM");         // 14 days
        live(w, "CCL", BASE, BASE.plusDays(14), details("childDependentId", kid));                                                // exactly 15
        violates(() -> create(w, "CCL", BASE.plusDays(100), BASE.plusDays(114), details("childDependentId", old)), "CHILD_AGE_LIMIT");   // 18 today -> not admissible
        live(w, "CCL", BASE.plusDays(40), BASE.plusDays(54), details("childDependentId", kid));
        live(w, "CCL", BASE.plusDays(80), BASE.plusDays(94), details("childDependentId", kid));                                   // third spell of the year
        violates(() -> create(w, "CCL", BASE.plusDays(120), BASE.plusDays(134), details("childDependentId", kid)), "SPELL_COUNT_EXCEEDED");   // fourth
        live(w, "CCL", BASE.plusYears(1).plusDays(5), BASE.plusYears(1).plusDays(19), details("childDependentId", kid));         // the next calendar year restarts the count
    }

    @Test void childCare_onlyWhenNoElAtCredit_appliesTenDaysInAdvance_exceptionForExtremeSituation_withEvidence() {
        Employee w = regular("CCB", Gender.FEMALE); Employee hr = regular("CCH", Gender.MALE);
        Long kid = child(w, LocalDate.now().minusYears(5), FamilyRelationshipType.DAUGHTER);
        LocalDate today = LocalDate.now(LeavePolicyService.IST);
        balance(w, "EL", today.getYear(), "5");
        violates(() -> create(w, "CCL", today.plusDays(30), today.plusDays(44), details("childDependentId", kid)), "EL_BALANCE_AVAILABLE");
        Employee w2 = regular("CCC", Gender.FEMALE); Long kid2 = child(w2, LocalDate.now().minusYears(5), FamilyRelationshipType.DAUGHTER);
        Long late = create(w2, "CCL", today.plusDays(9), today.plusDays(23), details("childDependentId", kid2));                    // 9 days ahead: the draft is fine ...
        violates(() -> submit(late), "INSUFFICIENT_ADVANCE_NOTICE");                                                                  // ... submission is where the notice is judged
        Long ok = create(w2, "CCL", today.plusDays(10), today.plusDays(24), details("childDependentId", kid2));                       // 10 days: exact boundary
        assertThat(ok).isNotNull();
        Long urgent = create(w2, "CCL", today.plusDays(300), today.plusDays(314), details("childDependentId", kid2, "extremeSituation", true));
        // (the waiver itself needs the hospitalisation evidence, and the 10-day rule is then not applied)
        violates(() -> submit(urgent), "EVIDENCE_REQUIRED");
        evidence(urgent, w2, "CHILD_ILLNESS_EVIDENCE", hr);
        assertThat(load(urgent).getAccountingMode()).isEqualTo("NON_DEBIT");
    }

    @Test void childCare_730DaysInEntireService_probationOnlyInExtremeSituation_maleRejected() {
        Employee w = regular("CCD", Gender.FEMALE); Long kid = child(w, BASE.minusYears(3), FamilyRelationshipType.SON);
        Long big = live(w, "CCL", BASE, BASE.plusDays(364), details("childDependentId", kid));                                      // 365 days
        LeaveApplication a = load(big);
        assertThat(a.getPolicySnapshot()).containsEntry("payConsequence", "PAID");
        violates(() -> create(w, "CCL", BASE.plusYears(1).plusDays(30), BASE.plusYears(1).plusDays(30 + 365), details("childDependentId", kid)), "CAREER_LIMIT_EXCEEDED");   // 366 more = 731
        live(w, "CCL", BASE.plusYears(1).plusDays(30), BASE.plusYears(1).plusDays(30 + 364), details("childDependentId", kid));                                      // 365 more = 730 exactly
        Employee probation = regular("CCP", Gender.FEMALE); probation.setStatus(EmployeeStatus.ON_PROBATION); employees.save(probation);
        Long k = child(probation, BASE.minusYears(3), FamilyRelationshipType.SON);
        violates(() -> create(probation, "CCL", BASE, BASE.plusDays(14), details("childDependentId", k)), "NOT_ADMISSIBLE_DURING_PROBATION");
        create(probation, "CCL", BASE, BASE.plusDays(14), details("childDependentId", k, "extremeSituation", true));
        violates(() -> create(regular("CCM", Gender.MALE), "CCL", BASE, BASE.plusDays(14), details("childDependentId", k)), "GENDER_NOT_ELIGIBLE");
    }

    // ---- Child Adoption Leave -------------------------------------------------------------------------------------------------------------------

    @Test void adoption_180DaysAfterAdoption_childBelowOneYear_fewerThanTwoChildren() {
        Employee w = regular("ADO", Gender.FEMALE); LocalDate adoption = BASE;
        create(w, "ADOPTION", adoption, adoption.plusDays(179), details("adoptionDate", adoption.toString(), "childDateOfBirth", adoption.minusMonths(11).toString()));   // exactly 180 days
        Employee w2 = regular("ADP", Gender.FEMALE);
        create(w2, "ADOPTION", adoption, adoption.plusDays(180), details("adoptionDate", adoption.toString(), "childDateOfBirth", adoption.minusMonths(11).toString()));   // end = adoption date + 180: allowed
        violates(() -> create(w2, "ADOPTION", adoption, adoption.plusDays(181), details("adoptionDate", adoption.toString(), "childDateOfBirth", adoption.minusMonths(11).toString())), "OUTSIDE_EVENT_WINDOW");
        violates(() -> create(w2, "ADOPTION", adoption, adoption.plusDays(30), details("adoptionDate", adoption.toString(), "childDateOfBirth", adoption.minusYears(1).toString())), "CHILD_AGE_LIMIT");   // one year old on the day
        create(w2, "ADOPTION", adoption, adoption.plusDays(30), details("adoptionDate", adoption.toString(), "childDateOfBirth", adoption.minusYears(1).plusDays(1).toString()));   // one day below one year
        violates(() -> create(w2, "ADOPTION", adoption.minusDays(1), adoption.plusDays(30), details("adoptionDate", adoption.toString(), "childDateOfBirth", adoption.minusMonths(3).toString())), "OUTSIDE_EVENT_WINDOW");
        Employee w3 = regular("ADQ", Gender.FEMALE); child(w3, adoption.minusYears(5), FamilyRelationshipType.SON); child(w3, adoption.minusYears(2), FamilyRelationshipType.SON);
        violates(() -> create(w3, "ADOPTION", adoption, adoption.plusDays(30), details("adoptionDate", adoption.toString(), "childDateOfBirth", adoption.minusMonths(3).toString())), "CHILDREN_LIMIT_EXCEEDED");
    }

    @Test void adoption_evidenceAtSubmission_nonDebit_combinedWithAnyLeave_cancellationRestoresNothingBecauseNothingWasDebited() {
        Employee w = regular("ADR", Gender.FEMALE); Employee hr = regular("ADH", Gender.MALE); LocalDate adoption = BASE;
        Long id = create(w, "ADOPTION", adoption, adoption.plusDays(100), details("adoptionDate", adoption.toString(), "childDateOfBirth", adoption.minusMonths(2).toString()));
        violates(() -> submit(id), "EVIDENCE_REQUIRED");
        evidence(id, w, "ADOPTION_EVIDENCE", hr); submit(id); sanction(id);
        balance(w, "CL", 2041, "8");
        assertThatThrownBy(() -> create(w, "CL", adoption.plusDays(101), adoption.plusDays(101), details())).isInstanceOf(IncompatibleLeaveCombinationException.class);   // CL side of the matrix
        leaveService.cancel(id);
        assertThat(load(id).getStatus()).isEqualTo(LeaveApplicationStatus.CANCELLED);
        assertThat(count("select count(*) from leave_balances where employee_id=? and leave_type_id=?", w.getId(), type("ADOPTION").getId())).isZero();
        assertThatThrownBy(() -> leaveService.cancel(id)).as("repeated cancellation").isInstanceOf(RuntimeException.class);
    }
}
