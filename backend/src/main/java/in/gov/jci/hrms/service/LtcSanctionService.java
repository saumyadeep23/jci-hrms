package in.gov.jci.hrms.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.dto.LtcEligibilityResult;
import in.gov.jci.hrms.dto.LtcSanctionCommand;
import in.gov.jci.hrms.dto.LtcSanctionResponse;
import in.gov.jci.hrms.entity.LtcEligibilityDecision;
import in.gov.jci.hrms.entity.LtcEntitlementLedger;
import in.gov.jci.hrms.entity.LtcEntitlementStatus;
import in.gov.jci.hrms.entity.LtcSanctionLedger;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.LtcEntitlementLedgerRepository;
import in.gov.jci.hrms.repository.LtcSanctionLedgerRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * LTC-6 sanction ledger service.
 *
 * <p>sanctionAndConsume is fully atomic: it locks the RESERVED entitlement,
 * re-validates eligibility, creates the immutable sanction snapshot, advances
 * the entitlement to CONSUMED, and commits — all in one transaction.
 * Any failure rolls back completely. Retry is safe via idempotency key.
 */
@Service
public class LtcSanctionService {

    static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final DateTimeFormatter REF_FMT = DateTimeFormatter.ofPattern("yyyy/MM");

    private final LtcEntitlementLedgerRepository entitlementRepository;
    private final LtcSanctionLedgerRepository sanctionRepository;
    private final LtcEligibilityService eligibilityService;
    private final ObjectMapper objectMapper;

    private Clock clock = Clock.system(IST);

    public LtcSanctionService(
            LtcEntitlementLedgerRepository entitlementRepository,
            LtcSanctionLedgerRepository sanctionRepository,
            LtcEligibilityService eligibilityService,
            ObjectMapper objectMapper) {
        this.entitlementRepository = entitlementRepository;
        this.sanctionRepository = sanctionRepository;
        this.eligibilityService = eligibilityService;
        this.objectMapper = objectMapper;
    }

    public void setClock(Clock clock) { this.clock = clock; }

    /**
     * Atomically creates a sanction and consumes the entitlement.
     *
     * <p>Idempotency: if the idempotency key is already present, returns the existing sanction.
     * Steps:
     * <ol>
     *   <li>Check idempotency key → return existing if found</li>
     *   <li>Lock RESERVED entitlement (SELECT FOR UPDATE)</li>
     *   <li>Validate it is RESERVED and within validity</li>
     *   <li>Re-validate current LTC-1 eligibility (fail-closed)</li>
     *   <li>Generate unique sanction reference</li>
     *   <li>Create immutable sanction snapshot</li>
     *   <li>Mark entitlement CONSUMED</li>
     *   <li>Commit atomically</li>
     * </ol>
     */
    @Transactional
    public LtcSanctionResponse sanctionAndConsume(LtcSanctionCommand command) {
        if (command.idempotencyKey() == null || command.idempotencyKey().isBlank()) {
            throw new BusinessRuleViolationException("idempotencyKey is required");
        }

        // Step 1: idempotency check
        Optional<LtcSanctionLedger> existing =
                sanctionRepository.findByIdempotencyKey(command.idempotencyKey());
        if (existing.isPresent()) {
            return toResponse(existing.get());
        }

        // Step 2: lock the entitlement
        LtcEntitlementLedger entitlement = entitlementRepository
                .findByIdForUpdate(command.entitlementId())
                .orElseThrow(() -> new BusinessRuleViolationException(
                        "Entitlement not found: " + command.entitlementId()));

        // Step 3: validate RESERVED status
        if (entitlement.getStatus() != LtcEntitlementStatus.RESERVED) {
            throw new BusinessRuleViolationException(
                    "Entitlement " + command.entitlementId() + " must be RESERVED before sanctioning "
                    + "(current: " + entitlement.getStatus() + ")");
        }

        // Step 3b: validate validity not expired
        LocalDate today = LocalDate.now(clock);
        if (today.isAfter(entitlement.effectiveValidityEnd())) {
            throw new BusinessRuleViolationException(
                    "Entitlement " + command.entitlementId()
                    + " validity expired on " + entitlement.effectiveValidityEnd());
        }

        // Step 4: re-validate LTC-1 eligibility
        Long employeeId = entitlement.getEmployee().getId();
        LtcEligibilityResult eligibility =
                eligibilityService.evaluate(employeeId, today, null);
        if (eligibility.decision() != LtcEligibilityDecision.ELIGIBLE) {
            throw new BusinessRuleViolationException(
                    "LTC-1 eligibility re-check failed for employee " + employeeId
                    + ": " + eligibility.decision() + " — " + eligibility.explanations());
        }

        // Step 5: generate sanction reference
        long seq = sanctionRepository.nextSanctionRefSeq();
        String sanctionRef = "LTC/" + ZonedDateTime.now(clock).format(REF_FMT)
                + "/" + String.format("%06d", seq);

        // Step 6: create snapshots
        String employeeSnapshot = buildEmployeeSnapshot(entitlement);
        String entitlementSnapshot = buildEntitlementSnapshot(entitlement, eligibility);

        // Step 7: create sanction record
        Instant sanctionedAt = Instant.now(clock);
        LtcSanctionLedger sanction = new LtcSanctionLedger();
        sanction.setSanctionReference(sanctionRef);
        sanction.setEntitlement(entitlement);
        sanction.setEmployee(entitlement.getEmployee());
        sanction.setEmployeeSnapshot(employeeSnapshot);
        sanction.setEntitlementSnapshot(entitlementSnapshot);
        sanction.setRegime(entitlement.getRegime());
        sanction.setEntitlementType(entitlement.getEntitlementType());
        sanction.setBlockStartYear(entitlement.getBlockStartYear());
        sanction.setBlockEndYear(entitlement.getBlockEndYear());
        sanction.setSubBlockStartYear(entitlement.getSubBlockStartYear());
        sanction.setSubBlockEndYear(entitlement.getSubBlockEndYear());
        sanction.setFreshRecruitServiceYear(entitlement.getFreshRecruitServiceYear());
        sanction.setCarryForward(entitlement.isCarryForward());
        sanction.setHomeTown(eligibility.resolvedHomeTown());
        sanction.setHomeTownSource(
                eligibility.homeTownSource() != null ? eligibility.homeTownSource().name() : null);

        // LTC-1 rule snapshot: use carry-forward rule if present, else first applied rule
        if (entitlement.getLtc1CarryForwardRuleCode() != null) {
            sanction.setLtc1RuleCode(entitlement.getLtc1CarryForwardRuleCode());
            sanction.setLtc1RuleVersion(entitlement.getLtc1CarryForwardRuleVersion());
        } else if (!eligibility.ruleVersions().isEmpty()) {
            var rv = eligibility.ruleVersions().get(0);
            sanction.setLtc1RuleCode(rv.ruleCode());
            sanction.setLtc1RuleVersion(rv.version());
        }

        // Journey / ALMS / TA-DA fields from command
        sanction.setJourneyFrom(command.journeyFrom());
        sanction.setJourneyTo(command.journeyTo());
        sanction.setJourneyStartDate(command.journeyStartDate());
        sanction.setJourneyEndDate(command.journeyEndDate());
        sanction.setTravellerCount(command.travellerCount());
        sanction.setAlmsLeaveType(command.almsLeaveType());
        sanction.setAlmsLeaveDays(command.almsLeaveDays());
        sanction.setTaEntitlementClass(command.taEntitlementClass());
        sanction.setDaEntitlementDays(command.daEntitlementDays());

        // Authority fields
        sanction.setRecommendingAuthorityId(command.recommendingAuthorityId());
        sanction.setRecommendingAuthorityName(command.recommendingAuthorityName());
        sanction.setSanctioningAuthorityId(command.sanctioningAuthorityId());
        sanction.setSanctioningAuthorityName(command.sanctioningAuthorityName());

        sanction.setSanctionedAt(sanctionedAt);
        sanction.setIdempotencyKey(command.idempotencyKey());
        sanction.setEntitlementVersionAtSanction(entitlement.getVersion());

        LtcSanctionLedger saved = sanctionRepository.save(sanction);

        // Step 8: mark entitlement CONSUMED
        entitlement.setStatus(LtcEntitlementStatus.CONSUMED);
        entitlement.setConsumedAt(sanctionedAt);
        entitlementRepository.save(entitlement);

        return toResponse(saved);
    }

    @Transactional(readOnly = true)
    public LtcSanctionResponse getSanction(Long sanctionId) {
        return sanctionRepository.findById(sanctionId)
                .map(this::toResponse)
                .orElseThrow(() -> new BusinessRuleViolationException(
                        "Sanction not found: " + sanctionId));
    }

    @Transactional(readOnly = true)
    public LtcSanctionResponse getSanctionByReference(String reference) {
        return sanctionRepository.findBySanctionReference(reference)
                .map(this::toResponse)
                .orElseThrow(() -> new BusinessRuleViolationException(
                        "Sanction not found: " + reference));
    }

    @Transactional(readOnly = true)
    public List<LtcSanctionResponse> getSanctionHistory(Long employeeId) {
        return sanctionRepository.findByEmployee_IdOrderBySanctionedAtDesc(employeeId)
                .stream().map(this::toResponse).toList();
    }

    // ---- Snapshot builders -------------------------------------------------------

    private String buildEmployeeSnapshot(LtcEntitlementLedger e) {
        try {
            var emp = e.getEmployee();
            var m = new java.util.LinkedHashMap<String, Object>();
            m.put("id", emp.getId());
            m.put("employeeCode", emp.getEmployeeCode());
            m.put("firstName", emp.getFirstName());
            m.put("lastName", emp.getLastName());
            m.put("dateOfJoining", emp.getDateOfJoining().toString());
            return objectMapper.writeValueAsString(m);
        } catch (Exception ex) {
            return "{}";
        }
    }

    private String buildEntitlementSnapshot(LtcEntitlementLedger e, LtcEligibilityResult eligibility) {
        try {
            return objectMapper.writeValueAsString(Map.of(
                    "id", e.getId(),
                    "regime", e.getRegime(),
                    "entitlementType", e.getEntitlementType(),
                    "originalValidityStart", e.getOriginalValidityStart().toString(),
                    "originalValidityEnd", e.getOriginalValidityEnd().toString(),
                    "carryForward", e.isCarryForward(),
                    "effectiveValidityEnd", e.effectiveValidityEnd().toString(),
                    "eligibilityDecision", eligibility.decision().name(),
                    "ltc1RuleVersions", eligibility.ruleVersions()
            ));
        } catch (Exception ex) {
            return "{}";
        }
    }

    // ---- Response mapper ---------------------------------------------------------

    private LtcSanctionResponse toResponse(LtcSanctionLedger s) {
        return new LtcSanctionResponse(
                s.getId(), s.getSanctionReference(),
                s.getEntitlement().getId(), s.getEmployee().getId(),
                s.getRegime(), s.getEntitlementType(),
                s.getBlockStartYear(), s.getBlockEndYear(),
                s.getSubBlockStartYear(), s.getSubBlockEndYear(),
                s.getFreshRecruitServiceYear(),
                s.isCarryForward(),
                s.getLtc1RuleCode(), s.getLtc1RuleVersion(),
                s.getHomeTown(), s.getHomeTownSource(),
                s.getJourneyFrom(), s.getJourneyTo(),
                s.getJourneyStartDate(), s.getJourneyEndDate(),
                s.getTravellerCount(),
                s.getAlmsLeaveType(), s.getAlmsLeaveDays(),
                s.getTaEntitlementClass(), s.getDaEntitlementDays(),
                s.getRecommendingAuthorityId(), s.getRecommendingAuthorityName(),
                s.getSanctioningAuthorityId(), s.getSanctioningAuthorityName(),
                s.getSanctionedAt(), s.getIdempotencyKey()
        );
    }
}
