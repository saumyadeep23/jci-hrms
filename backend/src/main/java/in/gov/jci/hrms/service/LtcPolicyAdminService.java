package in.gov.jci.hrms.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.dto.LtcChangeRequestDto;
import in.gov.jci.hrms.dto.LtcChangeRequestResponse;
import in.gov.jci.hrms.dto.LtcPolicyAuthorityResponse;
import in.gov.jci.hrms.dto.LtcPolicyRuleResponse;
import in.gov.jci.hrms.entity.LtcAuthorityStatus;
import in.gov.jci.hrms.entity.LtcChangeRequestStatus;
import in.gov.jci.hrms.entity.LtcChangeRequestType;
import in.gov.jci.hrms.entity.LtcPolicyAuthority;
import in.gov.jci.hrms.entity.LtcPolicyChangeRequest;
import in.gov.jci.hrms.entity.LtcPolicyRule;
import in.gov.jci.hrms.entity.LtcRuleStatus;
import in.gov.jci.hrms.entity.LtcRuleType;
import in.gov.jci.hrms.entity.LtcSourceClassification;
import in.gov.jci.hrms.entity.LtcSpecialDispensation;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.repository.LtcPolicyAuthorityRepository;
import in.gov.jci.hrms.repository.LtcPolicyChangeRequestRepository;
import in.gov.jci.hrms.repository.LtcPolicyRuleRepository;
import in.gov.jci.hrms.repository.LtcSpecialDispensationRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

@Service
@Transactional(readOnly = true)
public class LtcPolicyAdminService {

    private static final AtomicLong REQUEST_SEQ = new AtomicLong(1);

    private final LtcPolicyAuthorityRepository authorityRepository;
    private final LtcPolicyRuleRepository ruleRepository;
    private final LtcSpecialDispensationRepository dispensationRepository;
    private final LtcPolicyChangeRequestRepository changeRequestRepository;
    private final ObjectMapper objectMapper;

    public LtcPolicyAdminService(
            LtcPolicyAuthorityRepository authorityRepository,
            LtcPolicyRuleRepository ruleRepository,
            LtcSpecialDispensationRepository dispensationRepository,
            LtcPolicyChangeRequestRepository changeRequestRepository,
            ObjectMapper objectMapper) {
        this.authorityRepository = authorityRepository;
        this.ruleRepository = ruleRepository;
        this.dispensationRepository = dispensationRepository;
        this.changeRequestRepository = changeRequestRepository;
        this.objectMapper = objectMapper;
    }

    // ---------------------------------------------------------------- Authorities (read)

    public Page<LtcPolicyAuthorityResponse> listAuthorities(Pageable pageable) {
        return authorityRepository.findAll(pageable).map(a -> new LtcPolicyAuthorityResponse(
                a.getId(), a.getAuthorityType(), a.getIdentifier(), a.getTitle(),
                a.getIssueDate(), a.getEffectiveFrom(), a.getEffectiveTo(), a.getStatus(),
                a.getApplicability(),
                a.getSupersedes() != null ? a.getSupersedes().getId() : null,
                a.getSourceDocument(), a.getNotes(), a.getVersion(), a.getCreatedAt()));
    }

    public LtcPolicyAuthorityResponse getAuthority(Long id) {
        var a = authorityRepository.findById(id)
                .orElseThrow(() -> new MasterDataNotFoundException("LtcPolicyAuthority", id));
        return new LtcPolicyAuthorityResponse(
                a.getId(), a.getAuthorityType(), a.getIdentifier(), a.getTitle(),
                a.getIssueDate(), a.getEffectiveFrom(), a.getEffectiveTo(), a.getStatus(),
                a.getApplicability(),
                a.getSupersedes() != null ? a.getSupersedes().getId() : null,
                a.getSourceDocument(), a.getNotes(), a.getVersion(), a.getCreatedAt());
    }

    public List<LtcPolicyAuthorityResponse> listEffectiveAuthorities(LocalDate asOf) {
        return authorityRepository.findEffectiveAsOf(asOf).stream().map(a -> new LtcPolicyAuthorityResponse(
                a.getId(), a.getAuthorityType(), a.getIdentifier(), a.getTitle(),
                a.getIssueDate(), a.getEffectiveFrom(), a.getEffectiveTo(), a.getStatus(),
                a.getApplicability(), null, a.getSourceDocument(), a.getNotes(), a.getVersion(), a.getCreatedAt()))
                .toList();
    }

    // ---------------------------------------------------------------- Rules (read)

    public Page<LtcPolicyRuleResponse> listRules(LtcRuleStatus status, Pageable pageable) {
        if (status != null) {
            return ruleRepository.findByStatus(status, pageable).map(this::toRuleResponse);
        }
        return ruleRepository.findAll(pageable).map(this::toRuleResponse);
    }

    public LtcPolicyRuleResponse getRule(Long id) {
        return ruleRepository.findById(id)
                .map(this::toRuleResponse)
                .orElseThrow(() -> new MasterDataNotFoundException("LtcPolicyRule", id));
    }

    public List<LtcPolicyRuleResponse> getRuleHistory(String ruleCode) {
        return ruleRepository.findByRuleCodeOrderByVersionDesc(ruleCode).stream()
                .map(this::toRuleResponse).toList();
    }

    public List<LtcPolicyRuleResponse> getEffectiveRules(LocalDate asOf) {
        return ruleRepository.findAll().stream()
                .filter(r -> r.getStatus() == LtcRuleStatus.ACTIVE
                        && !r.getEffectiveFrom().isAfter(asOf)
                        && (r.getEffectiveTo() == null || !r.getEffectiveTo().isBefore(asOf)))
                .map(this::toRuleResponse).toList();
    }

    private LtcPolicyRuleResponse toRuleResponse(in.gov.jci.hrms.entity.LtcPolicyRule r) {
        return new LtcPolicyRuleResponse(
                r.getId(), r.getRuleCode(), r.getRuleType(),
                r.getAuthority().getId(), r.getAuthority().getIdentifier(),
                r.getTitle(), r.getVersion(), r.getEffectiveFrom(), r.getEffectiveTo(),
                r.getStatus(), r.getEmploymentCategory(),
                r.isAuthorityConfirmed(), r.isJciApplicabilityConfirmed(),
                r.getParameters(), r.getHumanDescription(), r.getSourceClause(),
                r.getCreatedAt());
    }

    // ---------------------------------------------------------------- Change requests (maker-checker)

    @Transactional
    public LtcChangeRequestResponse submitRequest(LtcChangeRequestDto dto, Long submittedByUserId) {
        // H5: Authority type requests are not automated — reject at submission, not silently at approval
        if (dto.requestType() == LtcChangeRequestType.ADD_AUTHORITY
                || dto.requestType() == LtcChangeRequestType.AMEND_AUTHORITY
                || dto.requestType() == LtcChangeRequestType.REVOKE_AUTHORITY) {
            throw new BusinessRuleViolationException(
                    "REQUEST_TYPE_NOT_SUPPORTED: " + dto.requestType()
                    + " authority change requests must be handled manually. "
                    + "Only ADD_RULE, AMEND_RULE, REVOKE_RULE, ADD_DISPENSATION, EXPIRE_DISPENSATION, "
                    + "and REVOKE_DISPENSATION are supported via automated maker-checker.");
        }
        var req = new LtcPolicyChangeRequest();
        req.setRequestNumber(generateRequestNumber());
        req.setRequestType(dto.requestType());
        req.setProposedPayload(dto.proposedPayload());
        req.setJustification(dto.justification());
        req.setSubmittedBy(submittedByUserId);
        if (dto.targetAuthorityId() != null) {
            req.setTargetAuthority(authorityRepository.getReferenceById(dto.targetAuthorityId()));
        }
        if (dto.targetRuleId() != null) {
            req.setTargetRule(ruleRepository.getReferenceById(dto.targetRuleId()));
        }
        if (dto.targetDispensationId() != null) {
            req.setTargetDispensation(dispensationRepository.getReferenceById(dto.targetDispensationId()));
        }
        req = changeRequestRepository.save(req);
        return toRequestResponse(req);
    }

    @Transactional
    public LtcChangeRequestResponse approveRequest(Long requestId, Long reviewerUserId, String remarks) {
        LtcPolicyChangeRequest req = changeRequestRepository.findById(requestId)
                .orElseThrow(() -> new MasterDataNotFoundException("LtcPolicyChangeRequest", requestId));
        if (req.getStatus() != LtcChangeRequestStatus.SUBMITTED) {
            throw new BusinessRuleViolationException("Request " + req.getRequestNumber() + " is not in SUBMITTED status.");
        }
        if (req.getSubmittedBy().equals(reviewerUserId)) {
            throw new BusinessRuleViolationException("SELF_APPROVAL_PROHIBITED: reviewer must differ from submitter.");
        }
        // Execute atomically — any failure rolls back the entire transaction; request stays SUBMITTED
        executeProposedChange(req, reviewerUserId);
        req.setStatus(LtcChangeRequestStatus.APPROVED);
        req.setReviewedBy(reviewerUserId);
        req.setReviewedAt(Instant.now());
        req.setReviewRemarks(remarks);
        return toRequestResponse(req);
    }

    private void executeProposedChange(LtcPolicyChangeRequest req, Long approverUserId) {
        Map<String, Object> payload = parsePayload(req.getProposedPayload());
        Instant now = Instant.now();
        LtcChangeRequestType type = req.getRequestType();
        if (type == LtcChangeRequestType.ADD_RULE) {
            executeAddRule(payload, approverUserId, now, req.getSubmittedBy());
        } else if (type == LtcChangeRequestType.AMEND_RULE) {
            executeAmendRule(req.getTargetRule(), payload, approverUserId, now, req.getSubmittedBy());
        } else if (type == LtcChangeRequestType.REVOKE_RULE) {
            executeRevokeRule(req.getTargetRule(), now, payload);
        } else if (type == LtcChangeRequestType.ADD_DISPENSATION) {
            executeAddDispensation(payload, approverUserId, now, req.getSubmittedBy());
        } else if (type == LtcChangeRequestType.EXPIRE_DISPENSATION) {
            executeExpireDispensation(req.getTargetDispensation(), payload);
        } else if (type == LtcChangeRequestType.REVOKE_DISPENSATION) {
            executeRevokeDispensation(req.getTargetDispensation());
        }
        // ADD_AUTHORITY, AMEND_AUTHORITY, REVOKE_AUTHORITY — not yet automated
    }

    private void executeAddRule(Map<String, Object> payload, Long approverUserId, Instant now, Long submitterUserId) {
        LtcPolicyRule rule = new LtcPolicyRule();
        rule.setRuleCode(requireStr(payload, "rule_code"));
        rule.setRuleType(LtcRuleType.valueOf(requireStr(payload, "rule_type")));
        rule.setAuthority(authorityRepository.getReferenceById(requireLong(payload, "authority_id")));
        rule.setTitle(requireStr(payload, "title"));
        rule.setEffectiveFrom(LocalDate.parse(requireStr(payload, "effective_from")));
        String eto = optStr(payload, "effective_to");
        if (eto != null) rule.setEffectiveTo(LocalDate.parse(eto));
        String empCat = optStr(payload, "employment_category");
        if (empCat != null) rule.setEmploymentCategory(empCat);
        rule.setAuthorityConfirmed(optBool(payload, "authority_confirmed", true));
        rule.setJciApplicabilityConfirmed(optBool(payload, "jci_applicability_confirmed", true));
        String params = optStr(payload, "parameters");
        rule.setParameters(params != null ? params : "{}");
        rule.setHumanDescription(requireStr(payload, "human_description"));
        rule.setSourceClause(optStr(payload, "source_clause"));
        String srcClass = optStr(payload, "source_classification");
        if (srcClass != null) rule.setSourceClassification(LtcSourceClassification.valueOf(srcClass));
        rule.setStatus(LtcRuleStatus.ACTIVE);
        rule.setSubmittedBy(submitterUserId);
        rule.setApprovedBy(approverUserId);
        rule.setApprovedAt(now);
        ruleRepository.save(rule);
    }

    private void executeAmendRule(LtcPolicyRule targetRef, Map<String, Object> payload,
                                   Long approverUserId, Instant now, Long submitterUserId) {
        if (targetRef == null) throw new BusinessRuleViolationException("AMEND_RULE requires a target_rule_id.");
        LtcPolicyRule current = ruleRepository.findById(targetRef.getId())
                .orElseThrow(() -> new MasterDataNotFoundException("LtcPolicyRule", targetRef.getId()));
        if (current.getStatus() != LtcRuleStatus.ACTIVE) {
            throw new BusinessRuleViolationException("Target rule " + current.getRuleCode()
                    + " v" + current.getVersion() + " is not ACTIVE; cannot amend.");
        }
        LocalDate newEffectiveFrom = LocalDate.parse(requireStr(payload, "effective_from"));
        // Supersede the current version; flush immediately so the GIST constraint sees it as
        // no longer ACTIVE before we insert the new ACTIVE version.
        current.setStatus(LtcRuleStatus.SUPERSEDED);
        current.setEffectiveTo(newEffectiveFrom.minusDays(1));
        current.setSupersededAt(now);
        ruleRepository.save(current);
        ruleRepository.flush();
        // Create new version, inheriting immutable identity fields; applying payload overrides
        LtcPolicyRule amended = new LtcPolicyRule();
        amended.setRuleCode(current.getRuleCode());
        amended.setRuleType(current.getRuleType());
        amended.setAuthority(current.getAuthority());
        amended.setVersion(current.getVersion() + 1);
        amended.setEffectiveFrom(newEffectiveFrom);
        String eto = optStr(payload, "effective_to");
        if (eto != null) amended.setEffectiveTo(LocalDate.parse(eto));
        String title = optStr(payload, "title");
        amended.setTitle(title != null ? title : current.getTitle());
        String empCat = optStr(payload, "employment_category");
        amended.setEmploymentCategory(empCat != null ? empCat : current.getEmploymentCategory());
        amended.setAuthorityConfirmed(optBool(payload, "authority_confirmed", current.isAuthorityConfirmed()));
        amended.setJciApplicabilityConfirmed(optBool(payload, "jci_applicability_confirmed", current.isJciApplicabilityConfirmed()));
        String params = optStr(payload, "parameters");
        amended.setParameters(params != null ? params : current.getParameters());
        String desc = optStr(payload, "human_description");
        amended.setHumanDescription(desc != null ? desc : current.getHumanDescription());
        String srcClause = optStr(payload, "source_clause");
        amended.setSourceClause(srcClause != null ? srcClause : current.getSourceClause());
        String srcClass = optStr(payload, "source_classification");
        amended.setSourceClassification(srcClass != null
                ? LtcSourceClassification.valueOf(srcClass) : current.getSourceClassification());
        amended.setStatus(LtcRuleStatus.ACTIVE);
        amended.setSubmittedBy(submitterUserId);
        amended.setApprovedBy(approverUserId);
        amended.setApprovedAt(now);
        ruleRepository.save(amended);
    }

    private void executeRevokeRule(LtcPolicyRule targetRef, Instant now, Map<String, Object> payload) {
        if (targetRef == null) throw new BusinessRuleViolationException("REVOKE_RULE requires a target_rule_id.");
        LtcPolicyRule rule = ruleRepository.findById(targetRef.getId())
                .orElseThrow(() -> new MasterDataNotFoundException("LtcPolicyRule", targetRef.getId()));
        if (rule.getStatus() != LtcRuleStatus.ACTIVE) {
            throw new BusinessRuleViolationException("Target rule " + rule.getRuleCode() + " is not ACTIVE; cannot revoke.");
        }
        // H1: business_effective_to is a policy date and must be explicitly provided by the submitter.
        // revokedAt is the system timestamp (when the revocation was processed), not a policy date.
        String businessEffectiveTo = requireStr(payload, "business_effective_to");
        rule.setStatus(LtcRuleStatus.REVOKED);
        rule.setEffectiveTo(LocalDate.parse(businessEffectiveTo));
        rule.setRevokedAt(now);
        ruleRepository.save(rule);
    }

    private void executeAddDispensation(Map<String, Object> payload, Long approverUserId, Instant now, Long submitterUserId) {
        LtcSpecialDispensation d = new LtcSpecialDispensation();
        d.setSchemeRef(requireStr(payload, "scheme_ref"));
        d.setTitle(requireStr(payload, "title"));
        d.setAuthority(authorityRepository.getReferenceById(requireLong(payload, "authority_id")));
        d.setEffectiveFrom(LocalDate.parse(requireStr(payload, "effective_from")));
        d.setEffectiveTo(LocalDate.parse(requireStr(payload, "effective_to")));
        d.setApplicability(optStr(payload, "applicability"));
        d.setRuleEffect(requireStr(payload, "rule_effect"));
        String effectTypeStr = optStr(payload, "effect_type");
        if (effectTypeStr != null) {
            d.setEffectType(in.gov.jci.hrms.entity.LtcDispensationEffectType.valueOf(effectTypeStr));
        }
        d.setEffectParameters(optStr(payload, "effect_parameters"));
        d.setStatus(LtcAuthorityStatus.ACTIVE);
        d.setSubmittedBy(submitterUserId);
        d.setApprovedBy(approverUserId);
        d.setApprovedAt(now);
        dispensationRepository.save(d);
    }

    private void executeExpireDispensation(LtcSpecialDispensation targetRef, Map<String, Object> payload) {
        if (targetRef == null) throw new BusinessRuleViolationException("EXPIRE_DISPENSATION requires a target_dispensation_id.");
        LtcSpecialDispensation d = dispensationRepository.findById(targetRef.getId())
                .orElseThrow(() -> new MasterDataNotFoundException("LtcSpecialDispensation", targetRef.getId()));
        if (d.getStatus() != LtcAuthorityStatus.ACTIVE) {
            throw new BusinessRuleViolationException("Dispensation " + d.getSchemeRef() + " is not ACTIVE.");
        }
        d.setEffectiveTo(LocalDate.parse(requireStr(payload, "effective_to")));
        dispensationRepository.save(d);
    }

    private void executeRevokeDispensation(LtcSpecialDispensation targetRef) {
        if (targetRef == null) throw new BusinessRuleViolationException("REVOKE_DISPENSATION requires a target_dispensation_id.");
        LtcSpecialDispensation d = dispensationRepository.findById(targetRef.getId())
                .orElseThrow(() -> new MasterDataNotFoundException("LtcSpecialDispensation", targetRef.getId()));
        if (d.getStatus() != LtcAuthorityStatus.ACTIVE) {
            throw new BusinessRuleViolationException("Dispensation " + d.getSchemeRef() + " is not ACTIVE.");
        }
        d.setStatus(LtcAuthorityStatus.REVOKED);
        dispensationRepository.save(d);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parsePayload(String json) {
        try {
            return objectMapper.readValue(json, Map.class);
        } catch (Exception e) {
            throw new BusinessRuleViolationException("MALFORMED_PROPOSED_PAYLOAD: " + e.getMessage());
        }
    }

    private String requireStr(Map<String, Object> payload, String key) {
        Object v = payload.get(key);
        if (v == null || v.toString().isBlank()) throw new BusinessRuleViolationException("Missing required field in payload: " + key);
        return v.toString();
    }

    private Long requireLong(Map<String, Object> payload, String key) {
        Object v = payload.get(key);
        if (v == null) throw new BusinessRuleViolationException("Missing required field in payload: " + key);
        if (v instanceof Number n) return n.longValue();
        throw new BusinessRuleViolationException("Field '" + key + "' must be a number.");
    }

    private String optStr(Map<String, Object> payload, String key) {
        Object v = payload.get(key);
        if (v == null || v.toString().isBlank()) return null;
        return v.toString();
    }

    private boolean optBool(Map<String, Object> payload, String key, boolean defaultValue) {
        Object v = payload.get(key);
        if (v == null) return defaultValue;
        if (v instanceof Boolean b) return b;
        return Boolean.parseBoolean(v.toString());
    }

    @Transactional
    public LtcChangeRequestResponse rejectRequest(Long requestId, Long reviewerUserId, String remarks) {
        LtcPolicyChangeRequest req = changeRequestRepository.findById(requestId)
                .orElseThrow(() -> new MasterDataNotFoundException("LtcPolicyChangeRequest", requestId));
        if (req.getStatus() != LtcChangeRequestStatus.SUBMITTED) {
            throw new BusinessRuleViolationException("Request " + req.getRequestNumber() + " is not in SUBMITTED status.");
        }
        if (req.getSubmittedBy().equals(reviewerUserId)) {
            throw new BusinessRuleViolationException("SELF_APPROVAL_PROHIBITED: reviewer must differ from submitter.");
        }
        req.setStatus(LtcChangeRequestStatus.REJECTED);
        req.setReviewedBy(reviewerUserId);
        req.setReviewedAt(Instant.now());
        req.setReviewRemarks(remarks);
        return toRequestResponse(req);
    }

    public Page<LtcChangeRequestResponse> listRequests(LtcChangeRequestStatus status, Pageable pageable) {
        if (status != null) {
            return changeRequestRepository.findByStatus(status, pageable).map(this::toRequestResponse);
        }
        return changeRequestRepository.findAll(pageable).map(this::toRequestResponse);
    }

    public LtcChangeRequestResponse getRequest(Long id) {
        return changeRequestRepository.findById(id)
                .map(this::toRequestResponse)
                .orElseThrow(() -> new MasterDataNotFoundException("LtcPolicyChangeRequest", id));
    }

    private LtcChangeRequestResponse toRequestResponse(LtcPolicyChangeRequest req) {
        return new LtcChangeRequestResponse(
                req.getId(), req.getRequestNumber(), req.getRequestType(), req.getStatus(),
                req.getTargetAuthority() != null ? req.getTargetAuthority().getId() : null,
                req.getTargetRule() != null ? req.getTargetRule().getId() : null,
                req.getTargetDispensation() != null ? req.getTargetDispensation().getId() : null,
                req.getProposedPayload(), req.getJustification(),
                req.getSubmittedBy(), req.getSubmittedAt(),
                req.getReviewedBy(), req.getReviewedAt(), req.getReviewRemarks());
    }

    private String generateRequestNumber() {
        return "LTC-REQ-" + System.currentTimeMillis() + "-" + REQUEST_SEQ.getAndIncrement();
    }
}
