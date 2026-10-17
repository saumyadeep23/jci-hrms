package in.gov.jci.hrms.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.dto.EmployeeTadaEntitlementResponse;
import in.gov.jci.hrms.dto.TadaChangeRequestRequest;
import in.gov.jci.hrms.dto.TadaChangeRequestResponse;
import in.gov.jci.hrms.dto.TadaJourneyEntitlementResponse;
import in.gov.jci.hrms.dto.TadaPolicySummaryResponse;
import in.gov.jci.hrms.dto.TadaPolicyRuleCatalogResponse;
import in.gov.jci.hrms.entity.TadaChangeAction;
import in.gov.jci.hrms.entity.TadaChangeTargetType;
import in.gov.jci.hrms.entity.TadaJourneyEntitlement;
import in.gov.jci.hrms.entity.TadaMasterChangeRequest;
import in.gov.jci.hrms.entity.TadaMasterChangeStatus;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.repository.TadaJourneyEntitlementRepository;
import in.gov.jci.hrms.repository.TadaMasterChangeRequestRepository;
import in.gov.jci.hrms.repository.TadaPolicyRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Maker-checker governance for tada_journey_entitlement. DRAFT (persisted, editable only by its
 * own maker) -> SUBMITTED -> VERIFIED -> PUBLISHED (mutation executed here, atomically) or
 * REJECTED. Mirrors TadaClaimService's own Draft->Submit->Verify->Approve convention for this
 * same TA/DA domain, and LtcPolicyAdminService's self-approval guard (the submitter can never
 * also verify or publish/reject their own request).
 *
 * <p>tada_rate_master governance was retired here (2026-10 TA/DA policy & entitlement
 * rectification) - that table is blank and was never an authoritative policy source; the four
 * other authoritative tables (tada_da_duration_slab, tada_local_tour_entitlement,
 * tada_outstation_entitlement, tada_road_entitlement) have no maker-checker support of their own
 * yet and are surfaced read-only via {@link #policyRuleCatalog} - a deliberate governance gap,
 * not an oversight; building it is substantial new scope, out of bounds for this rectification.
 *
 * <p>The currently PUBLISHED/ACTIVE journey-entitlement data remains authoritative for
 * entitlement resolution (TadaEntitlementResolutionService) throughout - nothing here is
 * consulted by it until a request reaches PUBLISHED.
 */
@Service
@Transactional(readOnly = true)
public class TadaMasterGovernanceService {

    private static final AtomicLong REQUEST_SEQ = new AtomicLong(1);

    private final TadaMasterChangeRequestRepository changeRequestRepository;
    private final TadaJourneyEntitlementRepository journeyEntitlementRepository;
    private final TadaPolicyRepository policyRepository;
    private final TadaEntitlementResolutionService entitlementResolutionService;
    private final ObjectMapper objectMapper;

    public TadaMasterGovernanceService(
            TadaMasterChangeRequestRepository changeRequestRepository,
            TadaJourneyEntitlementRepository journeyEntitlementRepository,
            TadaPolicyRepository policyRepository,
            TadaEntitlementResolutionService entitlementResolutionService,
            ObjectMapper objectMapper) {
        this.changeRequestRepository = changeRequestRepository;
        this.journeyEntitlementRepository = journeyEntitlementRepository;
        this.policyRepository = policyRepository;
        this.entitlementResolutionService = entitlementResolutionService;
        this.objectMapper = objectMapper;
    }

    // ---------------------------------------------------------------- Read surfaces

    public List<TadaPolicySummaryResponse> listPolicies() {
        return policyRepository.findAllByOrderByEffectiveFromDesc().stream().map(TadaPolicySummaryResponse::from).toList();
    }

    public List<TadaJourneyEntitlementResponse> listJourneyEntitlements(Long policyId) {
        return journeyEntitlementRepository.findByPolicy_Id(policyId).stream()
                .map(TadaJourneyEntitlementResponse::from).toList();
    }

    public EmployeeTadaEntitlementResponse previewForEmployee(Long employeeId) {
        return entitlementResolutionService.resolveForEmployee(employeeId);
    }

    public TadaPolicyRuleCatalogResponse policyRuleCatalog(Long policyId) { return entitlementResolutionService.catalogForPolicy(policyId); }

    public Page<TadaChangeRequestResponse> listRequests(TadaMasterChangeStatus status, Pageable pageable) {
        Page<TadaMasterChangeRequest> page = status != null
                ? changeRequestRepository.findByStatus(status, pageable)
                : changeRequestRepository.findAll(pageable);
        return page.map(r -> TadaChangeRequestResponse.from(r, parsePayload(r.getProposedPayload())));
    }

    public TadaChangeRequestResponse getRequest(Long id) {
        TadaMasterChangeRequest r = findRequestOrThrow(id);
        return TadaChangeRequestResponse.from(r, parsePayload(r.getProposedPayload()));
    }

    // ---------------------------------------------------------------- Maker: draft + submit

    @Transactional
    public TadaChangeRequestResponse createDraft(TadaChangeRequestRequest request, Long makerId) {
        if (request.targetType() == TadaChangeTargetType.RATE) {
            throw new BusinessRuleViolationException(
                    "TA/DA rate-master governance has been retired - tada_rate_master is blank and was "
                    + "never an authoritative policy source. Rate change requests can no longer be created.");
        }
        if (request.action() == TadaChangeAction.ADD) {
            throw new BusinessRuleViolationException(
                    "Adding a new journey entitlement combination is not supported via this change-request flow; "
                    + "only AMEND/REVOKE of an existing row are.");
        }
        if (request.targetEntitlementId() == null) {
            throw new BusinessRuleViolationException("AMEND/REVOKE of a journey entitlement requires targetEntitlementId.");
        }

        TadaJourneyEntitlement targetEntitlement = journeyEntitlementRepository.findById(request.targetEntitlementId())
                .orElseThrow(() -> new MasterDataNotFoundException("TadaJourneyEntitlement", request.targetEntitlementId()));
        Map<String, Object> previous = new LinkedHashMap<>();
        previous.put("admissible", targetEntitlement.isAdmissible());
        previous.put("class_code", targetEntitlement.getClassCode());
        previous.put("class_label", targetEntitlement.getClassLabel());
        previous.put("fare_basis", targetEntitlement.getFareBasis());
        previous.put("fare_limit", targetEntitlement.getFareLimit());
        previous.put("conditions", targetEntitlement.getConditions());
        previous.put("active", targetEntitlement.isActive());

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("proposed", request.proposedFields());
        payload.put("previous", previous);

        TadaMasterChangeRequest req = new TadaMasterChangeRequest(
                generateRequestNumber(), request.targetType(), request.action(),
                writePayload(payload), request.effectiveFrom(), request.justification(), makerId);
        req.setTargetEntitlement(targetEntitlement);
        req = changeRequestRepository.save(req);
        return TadaChangeRequestResponse.from(req, payload);
    }

    @Transactional
    public TadaChangeRequestResponse submit(Long requestId, Long makerId) {
        TadaMasterChangeRequest req = findRequestOrThrow(requestId);
        requireStatus(req, TadaMasterChangeStatus.DRAFT);
        if (!req.getCreatedBy().equals(makerId)) {
            throw new BusinessRuleViolationException("Only the request's own maker can submit it.");
        }
        req.setStatus(TadaMasterChangeStatus.SUBMITTED);
        req.setSubmittedBy(makerId);
        req.setSubmittedAt(Instant.now());
        return TadaChangeRequestResponse.from(req, parsePayload(req.getProposedPayload()));
    }

    // ---------------------------------------------------------------- Checker: verify + publish/reject

    @Transactional
    public TadaChangeRequestResponse verify(Long requestId, Long verifierId, String remarks) {
        TadaMasterChangeRequest req = findRequestOrThrow(requestId);
        requireStatus(req, TadaMasterChangeStatus.SUBMITTED);
        requireNotSelf(req, verifierId, "verify");
        req.setStatus(TadaMasterChangeStatus.VERIFIED);
        req.setVerifiedBy(verifierId);
        req.setVerifiedAt(Instant.now());
        req.setVerifyRemarks(remarks);
        return TadaChangeRequestResponse.from(req, parsePayload(req.getProposedPayload()));
    }

    @Transactional
    public TadaChangeRequestResponse publish(Long requestId, Long publisherId, String remarks) {
        TadaMasterChangeRequest req = findRequestOrThrow(requestId);
        requireStatus(req, TadaMasterChangeStatus.VERIFIED);
        requireNotSelf(req, publisherId, "publish");

        Map<String, Object> payload = parsePayload(req.getProposedPayload());
        @SuppressWarnings("unchecked")
        Map<String, Object> proposed = (Map<String, Object>) payload.getOrDefault("proposed", Map.of());
        Instant now = Instant.now();

        if (req.getTargetType() == TadaChangeTargetType.RATE) {
            throw new BusinessRuleViolationException(
                    "TA/DA rate-master governance has been retired - tada_rate_master is blank and unused. "
                    + "This request cannot be published.");
        }
        executeEntitlementPublish(req, proposed);

        req.setStatus(TadaMasterChangeStatus.PUBLISHED);
        req.setDecidedBy(publisherId);
        req.setDecidedAt(now);
        req.setDecisionRemarks(remarks);
        return TadaChangeRequestResponse.from(req, payload);
    }

    @Transactional
    public TadaChangeRequestResponse reject(Long requestId, Long deciderId, String remarks) {
        TadaMasterChangeRequest req = findRequestOrThrow(requestId);
        if (req.getStatus() != TadaMasterChangeStatus.SUBMITTED && req.getStatus() != TadaMasterChangeStatus.VERIFIED) {
            throw new BusinessRuleViolationException(
                    "Request " + req.getRequestNumber() + " must be SUBMITTED or VERIFIED to reject but is " + req.getStatus());
        }
        requireNotSelf(req, deciderId, "reject");
        req.setStatus(TadaMasterChangeStatus.REJECTED);
        req.setDecidedBy(deciderId);
        req.setDecidedAt(Instant.now());
        req.setDecisionRemarks(remarks);
        return TadaChangeRequestResponse.from(req, parsePayload(req.getProposedPayload()));
    }

    // ---------------------------------------------------------------- Publish execution

    private void executeEntitlementPublish(TadaMasterChangeRequest req, Map<String, Object> proposed) {
        TadaJourneyEntitlement current = journeyEntitlementRepository.findById(req.getTargetEntitlement().getId())
                .orElseThrow(() -> new MasterDataNotFoundException("TadaJourneyEntitlement", req.getTargetEntitlement().getId()));

        if (req.getAction() == TadaChangeAction.REVOKE) {
            current.setActive(false);
            journeyEntitlementRepository.save(current);
            return;
        }

        current.setAdmissible(optBool(proposed, "admissible", current.isAdmissible()));
        current.setClassCode(optStr(proposed, "class_code", current.getClassCode()));
        current.setClassLabel(optStr(proposed, "class_label", current.getClassLabel()));
        current.setFareBasis(optStr(proposed, "fare_basis", current.getFareBasis()));
        current.setFareLimit(optDecimal(proposed, "fare_limit", current.getFareLimit()));
        current.setConditions(optStr(proposed, "conditions", current.getConditions()));
        current.setActive(optBool(proposed, "active", current.isActive()));
        journeyEntitlementRepository.save(current);
    }

    // ---------------------------------------------------------------- Helpers

    private void requireStatus(TadaMasterChangeRequest req, TadaMasterChangeStatus expected) {
        if (req.getStatus() != expected) {
            throw new BusinessRuleViolationException(
                    "Request " + req.getRequestNumber() + " must be " + expected + " but is " + req.getStatus());
        }
    }

    private void requireNotSelf(TadaMasterChangeRequest req, Long actorId, String action) {
        if (req.getSubmittedBy() != null && req.getSubmittedBy().equals(actorId)) {
            throw new BusinessRuleViolationException("SELF_APPROVAL_PROHIBITED: the maker cannot " + action + " their own request.");
        }
    }

    private TadaMasterChangeRequest findRequestOrThrow(Long id) {
        return changeRequestRepository.findById(id)
                .orElseThrow(() -> new MasterDataNotFoundException("TadaMasterChangeRequest", id));
    }

    private String generateRequestNumber() {
        return "TADA-REQ-" + System.currentTimeMillis() + "-" + REQUEST_SEQ.getAndIncrement();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parsePayload(String json) {
        try {
            return objectMapper.readValue(json, Map.class);
        } catch (Exception e) {
            throw new BusinessRuleViolationException("MALFORMED_PROPOSED_PAYLOAD: " + e.getMessage());
        }
    }

    private String writePayload(Map<String, Object> payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (Exception e) {
            throw new BusinessRuleViolationException("Could not serialize proposed payload: " + e.getMessage());
        }
    }

    private BigDecimal optDecimal(Map<String, Object> payload, String key, BigDecimal fallback) {
        Object v = payload.get(key);
        if (v == null) return fallback;
        return new BigDecimal(v.toString());
    }

    private String optStr(Map<String, Object> payload, String key, String fallback) {
        Object v = payload.get(key);
        if (v == null) return fallback;
        return v.toString();
    }

    private boolean optBool(Map<String, Object> payload, String key, boolean fallback) {
        Object v = payload.get(key);
        if (v == null) return fallback;
        if (v instanceof Boolean b) return b;
        return Boolean.parseBoolean(v.toString());
    }
}
