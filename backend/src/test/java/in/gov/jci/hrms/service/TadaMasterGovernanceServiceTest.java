package in.gov.jci.hrms.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.dto.TadaChangeRequestRequest;
import in.gov.jci.hrms.dto.TadaChangeRequestResponse;
import in.gov.jci.hrms.entity.TadaChangeAction;
import in.gov.jci.hrms.entity.TadaChangeTargetType;
import in.gov.jci.hrms.entity.TadaJourneyEntitlement;
import in.gov.jci.hrms.entity.TadaMasterChangeRequest;
import in.gov.jci.hrms.entity.TadaMasterChangeStatus;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.TadaJourneyEntitlementRepository;
import in.gov.jci.hrms.repository.TadaMasterChangeRequestRepository;
import in.gov.jci.hrms.repository.TadaPolicyRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.lang.reflect.Constructor;
import java.time.LocalDate;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * TA/DA Master Management governance - tada_journey_entitlement only. tada_rate_master
 * governance was retired (that table is blank and was never an authoritative policy source);
 * any attempt to create or publish a RATE-targeted change request must fail clearly rather than
 * silently doing nothing or touching the table.
 */
@ExtendWith(MockitoExtension.class)
class TadaMasterGovernanceServiceTest {

    private static final Long MAKER_ID = 10L;
    private static final Long CHECKER_ID = 20L;
    private static final Long ENTITLEMENT_ID = 50L;
    private static final Long REQUEST_ID = 60L;

    @Mock private TadaMasterChangeRequestRepository changeRequestRepository;
    @Mock private TadaJourneyEntitlementRepository journeyEntitlementRepository;
    @Mock private TadaPolicyRepository policyRepository;
    @Mock private TadaEntitlementResolutionService entitlementResolutionService;

    private TadaMasterGovernanceService service;

    @BeforeEach
    void setUp() {
        service = new TadaMasterGovernanceService(changeRequestRepository,
                journeyEntitlementRepository, policyRepository,
                entitlementResolutionService, new ObjectMapper());
    }

    private void stubChangeRequestSaveReturnsSameInstance() {
        when(changeRequestRepository.save(any(TadaMasterChangeRequest.class))).thenAnswer(inv -> {
            TadaMasterChangeRequest saved = inv.getArgument(0);
            if (saved.getId() == null) ReflectionTestUtils.setField(saved, "id", REQUEST_ID);
            return saved;
        });
    }

    @SuppressWarnings("unchecked")
    private static <T> T newProtectedInstance(Class<T> type) {
        try {
            Constructor<T> ctor = type.getDeclaredConstructor();
            ctor.setAccessible(true);
            return ctor.newInstance();
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        }
    }

    private TadaJourneyEntitlement entitlementRow(boolean admissible, boolean active) {
        TadaJourneyEntitlement row = newProtectedInstance(TadaJourneyEntitlement.class);
        ReflectionTestUtils.setField(row, "id", ENTITLEMENT_ID);
        ReflectionTestUtils.setField(row, "journeyMode", "AIR");
        ReflectionTestUtils.setField(row, "travelCategory", "STANDARD");
        ReflectionTestUtils.setField(row, "admissible", admissible);
        ReflectionTestUtils.setField(row, "classCode", "ECONOMY");
        ReflectionTestUtils.setField(row, "active", active);
        return row;
    }

    // ---- tada_rate_master governance is retired: RATE requests are rejected outright ----

    @Test
    void createDraft_rateTargetType_rejectedOutright() {
        TadaChangeRequestRequest request = new TadaChangeRequestRequest(
                TadaChangeTargetType.RATE, TadaChangeAction.AMEND, null,
                Map.of("room_rent_ceiling", 1200), LocalDate.of(2027, 1, 1), "Annual revision");

        assertThatThrownBy(() -> service.createDraft(request, MAKER_ID))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("retired");
    }

    @Test
    void publish_strayRateTargetedRequest_rejectedRatherThanSilentlyDoingNothing() {
        TadaMasterChangeRequest req = verifiedRequestFor(TadaChangeTargetType.RATE, TadaChangeAction.AMEND, Map.of());

        assertThatThrownBy(() -> service.publish(REQUEST_ID, CHECKER_ID, "approved"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("retired");
    }

    // ---- createDraft: journey entitlement only, AMEND/REVOKE of an existing row ----

    @Test
    void createDraft_add_rejected() {
        TadaChangeRequestRequest request = new TadaChangeRequestRequest(
                TadaChangeTargetType.JOURNEY_ENTITLEMENT, TadaChangeAction.ADD, null,
                Map.of(), LocalDate.of(2027, 1, 1), "reason");

        assertThatThrownBy(() -> service.createDraft(request, MAKER_ID))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("not supported");
    }

    @Test
    void createDraft_amend_capturesPreviousValuesAlongsideProposed() {
        stubChangeRequestSaveReturnsSameInstance();
        TadaJourneyEntitlement row = entitlementRow(true, true);
        when(journeyEntitlementRepository.findById(ENTITLEMENT_ID)).thenReturn(Optional.of(row));

        TadaChangeRequestRequest request = new TadaChangeRequestRequest(
                TadaChangeTargetType.JOURNEY_ENTITLEMENT, TadaChangeAction.AMEND, ENTITLEMENT_ID,
                Map.of("class_label", "Business"), LocalDate.of(2027, 1, 1), "Annual revision");

        TadaChangeRequestResponse response = service.createDraft(request, MAKER_ID);

        assertThat(response.status()).isEqualTo(TadaMasterChangeStatus.DRAFT);
        assertThat(response.createdBy()).isEqualTo(MAKER_ID);
        assertThat(response.proposedPayload().get("previous")).asInstanceOf(org.assertj.core.api.InstanceOfAssertFactories.MAP)
                .containsEntry("class_code", "ECONOMY");
        assertThat(response.proposedPayload().get("proposed")).asInstanceOf(org.assertj.core.api.InstanceOfAssertFactories.MAP)
                .containsEntry("class_label", "Business");
    }

    // ---- submit: only the maker may submit their own draft ----

    @Test
    void submit_byAnotherEmployee_throws() {
        TadaMasterChangeRequest req = new TadaMasterChangeRequest("TADA-REQ-1", TadaChangeTargetType.JOURNEY_ENTITLEMENT,
                TadaChangeAction.REVOKE, "{\"proposed\":{},\"previous\":{}}", LocalDate.of(2027, 1, 1), "reason", MAKER_ID);
        ReflectionTestUtils.setField(req, "id", REQUEST_ID);
        when(changeRequestRepository.findById(REQUEST_ID)).thenReturn(Optional.of(req));

        assertThatThrownBy(() -> service.submit(REQUEST_ID, CHECKER_ID))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("own maker");
    }

    // ---- verify/publish/reject: self-approval is always prohibited ----

    @Test
    void verify_bySubmitter_throwsSelfApprovalProhibited() {
        submittedRequest();

        assertThatThrownBy(() -> service.verify(REQUEST_ID, MAKER_ID, "looks fine"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("SELF_APPROVAL_PROHIBITED");
    }

    @Test
    void publish_bySubmitter_throwsSelfApprovalProhibited() {
        verifiedRequest();

        assertThatThrownBy(() -> service.publish(REQUEST_ID, MAKER_ID, "approved"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("SELF_APPROVAL_PROHIBITED");
    }

    @Test
    void reject_bySubmitter_throwsSelfApprovalProhibited() {
        submittedRequest();

        assertThatThrownBy(() -> service.reject(REQUEST_ID, MAKER_ID, "no"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("SELF_APPROVAL_PROHIBITED");
    }

    @Test
    void verify_byDifferentEmployee_movesToVerified() {
        submittedRequest();

        TadaChangeRequestResponse response = service.verify(REQUEST_ID, CHECKER_ID, "checked");

        assertThat(response.status()).isEqualTo(TadaMasterChangeStatus.VERIFIED);
    }

    // ---- publish: journey entitlement AMEND/REVOKE ----

    @Test
    void publish_entitlementAmend_updatesFieldsInPlace() {
        TadaJourneyEntitlement row = entitlementRow(true, true);
        when(journeyEntitlementRepository.findById(ENTITLEMENT_ID)).thenReturn(Optional.of(row));
        TadaMasterChangeRequest req = verifiedRequestFor(TadaChangeTargetType.JOURNEY_ENTITLEMENT, TadaChangeAction.AMEND,
                Map.of("admissible", false, "class_label", "Business"));
        req.setTargetEntitlement(row);

        service.publish(REQUEST_ID, CHECKER_ID, "approved");

        assertThat(row.isAdmissible()).isFalse();
        assertThat(row.getClassLabel()).isEqualTo("Business");
    }

    @Test
    void publish_entitlementRevoke_onlyDeactivates() {
        TadaJourneyEntitlement row = entitlementRow(true, true);
        when(journeyEntitlementRepository.findById(ENTITLEMENT_ID)).thenReturn(Optional.of(row));
        TadaMasterChangeRequest req = verifiedRequestFor(TadaChangeTargetType.JOURNEY_ENTITLEMENT, TadaChangeAction.REVOKE, Map.of());
        req.setTargetEntitlement(row);

        service.publish(REQUEST_ID, CHECKER_ID, "approved");

        assertThat(row.isActive()).isFalse();
        assertThat(row.isAdmissible()).isTrue();
    }

    // ---- helpers ----

    private TadaMasterChangeRequest submittedRequest() {
        TadaMasterChangeRequest req = new TadaMasterChangeRequest("TADA-REQ-1", TadaChangeTargetType.JOURNEY_ENTITLEMENT,
                TadaChangeAction.REVOKE, "{\"proposed\":{},\"previous\":{}}", LocalDate.of(2027, 1, 1), "reason", MAKER_ID);
        ReflectionTestUtils.setField(req, "id", REQUEST_ID);
        req.setStatus(TadaMasterChangeStatus.SUBMITTED);
        req.setSubmittedBy(MAKER_ID);
        when(changeRequestRepository.findById(REQUEST_ID)).thenReturn(Optional.of(req));
        return req;
    }

    private TadaMasterChangeRequest verifiedRequest() {
        TadaMasterChangeRequest req = submittedRequest();
        req.setStatus(TadaMasterChangeStatus.VERIFIED);
        req.setVerifiedBy(CHECKER_ID);
        return req;
    }

    private TadaMasterChangeRequest verifiedRequestFor(TadaChangeTargetType targetType, TadaChangeAction action, Map<String, Object> proposed) {
        String payload = toPayloadJson(proposed);
        TadaMasterChangeRequest req = new TadaMasterChangeRequest("TADA-REQ-2", targetType,
                action, payload, LocalDate.of(2027, 1, 1), "reason", MAKER_ID);
        ReflectionTestUtils.setField(req, "id", REQUEST_ID);
        req.setStatus(TadaMasterChangeStatus.VERIFIED);
        req.setSubmittedBy(MAKER_ID);
        req.setVerifiedBy(CHECKER_ID);
        when(changeRequestRepository.findById(REQUEST_ID)).thenReturn(Optional.of(req));
        return req;
    }

    private String toPayloadJson(Map<String, Object> proposed) {
        try {
            return new ObjectMapper().writeValueAsString(Map.of("proposed", proposed, "previous", Map.of()));
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
