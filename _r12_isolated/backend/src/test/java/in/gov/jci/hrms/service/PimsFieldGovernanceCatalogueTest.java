package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.PersonalParticularType;
import in.gov.jci.hrms.entity.PimsGovernanceRoute;
import in.gov.jci.hrms.entity.PimsVerificationDomain;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.service.PimsFieldGovernanceCatalogue.FieldRule;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Workflow-ownership and governance-route invariants of the P6 field catalogue (no database needed). */
class PimsFieldGovernanceCatalogueTest {

    private static PimsGovernanceRoute route(String field) {
        return PimsFieldGovernanceCatalogue.find(field).orElseThrow(() -> new AssertionError("missing catalogue entry " + field)).route();
    }

    @Test void fieldCodesAreUnique_andEveryDomainHasGovernedFields() {
        List<String> codes = PimsFieldGovernanceCatalogue.all().stream().map(FieldRule::fieldCode).toList();
        assertThat(codes).doesNotHaveDuplicates();
        Set<PimsVerificationDomain> covered = PimsFieldGovernanceCatalogue.all().stream().map(FieldRule::domain).collect(Collectors.toSet());
        assertThat(covered).containsExactlyInAnyOrder(PimsVerificationDomain.values());
    }

    @Test void everyGenericPersonalParticularChangeRequestType_isAChangeRequestRoute_neverWorkflowControlled() {
        Map<PersonalParticularType, String> fieldOf = Map.of(
                PersonalParticularType.EWS, "isEws", PersonalParticularType.EX_SERVICEMEN, "exServicemen",
                PersonalParticularType.DISABILITY_PARTICULARS, "disabilityParticulars", PersonalParticularType.RELIGION, "religion",
                PersonalParticularType.MOTHER_LANGUAGE, "motherLanguage");
        assertThat(fieldOf.keySet()).as("a new PersonalParticularType must be classified here").containsExactlyInAnyOrder(PersonalParticularType.values());
        fieldOf.forEach((type, field) -> assertThat(route(field)).as(type.name())
                .isIn(PimsGovernanceRoute.CHANGE_REQUEST, PimsGovernanceRoute.RESTRICTED_CHANGE_REQUEST));
    }

    @Test void workflowControlledFields_cannotBeReachedByAGenericChangeRequest() {
        // The seven fields EmployeeService's generic update rejects (PIMS Phase 2B-2) plus the service events named by P6.
        for (String field : List.of("department", "designation", "dateOfJoining", "status", "regionalOffice", "dpc", "post",
                "gradeAndPay", "confirmation", "promotion", "transfer", "retirement", "separation")) {
            assertThat(route(field)).as(field).isEqualTo(PimsGovernanceRoute.WORKFLOW_CONTROLLED);
            assertThat(PimsFieldGovernanceCatalogue.find(field).orElseThrow().domain()).isEqualTo(PimsVerificationDomain.SERVICE_POSTING);
        }
    }

    @Test void directSelfUpdate_isExactlyTheApprovedContactFields_andCannotBeExpanded() {
        Set<String> direct = PimsFieldGovernanceCatalogue.all().stream().filter(r -> r.route() == PimsGovernanceRoute.DIRECT_SELF_UPDATE).map(FieldRule::fieldCode).collect(Collectors.toSet());
        assertThat(direct).containsExactlyInAnyOrder("personalEmail", "personalMobile");
    }

    @Test void derivedAndSystemFields_areSystemControlled_andServiceBookNumberIsPermanentlyLocked() {
        assertThat(route("nationalMinorityClassification")).isEqualTo(PimsGovernanceRoute.SYSTEM_CONTROLLED);
        assertThat(route("employeeCode")).isEqualTo(PimsGovernanceRoute.SYSTEM_CONTROLLED);
        assertThat(route("serviceBookNumber")).isEqualTo(PimsGovernanceRoute.PERMANENTLY_LOCKED);
        assertThat(PimsFieldGovernanceCatalogue.discrepancyAllowed(PimsFieldGovernanceCatalogue.find("serviceBookNumber").orElseThrow())).isTrue();
    }

    @Test void specialisedDomains_resolveToTheirExistingWorkflows() {
        for (String field : List.of("permanentAddress", "bankAccount", "qualification", "familyNominee")) {
            assertThat(route(field)).as(field).isEqualTo(PimsGovernanceRoute.SPECIALISED_WORKFLOW);
        }
    }

    @Test void serviceBookEvents_areOnlyServiceSignificantEntries_contactAndProfileEditsAreNot() {
        for (FieldRule rule : PimsFieldGovernanceCatalogue.all()) {
            if (rule.serviceSignificant()) {
                assertThat(rule.domain()).as(rule.fieldCode()).isEqualTo(PimsVerificationDomain.SERVICE_POSTING);
            }
        }
        assertThat(PimsFieldGovernanceCatalogue.find("personalEmail").orElseThrow().serviceSignificant()).isFalse();
        assertThat(PimsFieldGovernanceCatalogue.find("personalMobile").orElseThrow().serviceSignificant()).isFalse();
    }

    @Test void discrepancyIsNotAvailableForFieldsTheEmployeeMayChangeDirectly() {
        assertThat(PimsFieldGovernanceCatalogue.discrepancyAllowed(PimsFieldGovernanceCatalogue.find("personalEmail").orElseThrow())).isFalse();
        assertThat(PimsFieldGovernanceCatalogue.discrepancyAllowed(PimsFieldGovernanceCatalogue.find("dateOfBirth").orElseThrow())).isTrue();
    }

    @Test void unknownField_isNotResolvable() {
        assertThat(PimsFieldGovernanceCatalogue.find("nope")).isEmpty();
        assertThat(PimsFieldGovernanceCatalogue.find(null)).isEmpty();
    }

    @Test void freeTextGuard_rejectsAadhaarAndPanShapedValues_butAllowsOrdinaryDescriptions() {
        assertThatThrownBy(() -> PimsDataVerificationService.assertNoSensitiveIdentifiers("Aadhaar is 1234 5678 9012")).isInstanceOf(BusinessRuleViolationException.class);
        assertThatThrownBy(() -> PimsDataVerificationService.assertNoSensitiveIdentifiers("aadhaar 123456789012")).isInstanceOf(BusinessRuleViolationException.class);
        assertThatThrownBy(() -> PimsDataVerificationService.assertNoSensitiveIdentifiers("1234-5678-9012")).isInstanceOf(BusinessRuleViolationException.class);
        assertThatThrownBy(() -> PimsDataVerificationService.assertNoSensitiveIdentifiers("PAN abcde1234f is wrong")).isInstanceOf(BusinessRuleViolationException.class);
        assertThatCode(() -> PimsDataVerificationService.assertNoSensitiveIdentifiers("Date of birth differs from the service register, entry dated 12 March 1990")).doesNotThrowAnyException();
        assertThatCode(() -> PimsDataVerificationService.assertNoSensitiveIdentifiers(null)).doesNotThrowAnyException();
    }
}
