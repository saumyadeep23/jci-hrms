package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.LtcEligibilityResult;
import in.gov.jci.hrms.dto.LtcEligibilityResult.LtcBlockContext;
import in.gov.jci.hrms.dto.LtcEntitlementHistoryEntry;
import in.gov.jci.hrms.dto.LtcEntitlementSummary;
import in.gov.jci.hrms.dto.LtcEntitlementSummary.EntitlementRow;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.LtcEligibilityDecision;
import in.gov.jci.hrms.entity.LtcEntitlementLedger;
import in.gov.jci.hrms.entity.LtcEntitlementStatus;
import in.gov.jci.hrms.entity.LtcGovtNotification;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.AuditLogRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.LtcEntitlementLedgerRepository;
import in.gov.jci.hrms.repository.LtcGovtNotificationRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * LTC-2 entitlement ledger engine.
 *
 * <p>Derives entitlements from LTC-1 eligibility results.
 * Manages AVAILABLE → RESERVED → CONSUMED and AVAILABLE → EXPIRED lifecycle.
 * All generation is idempotent: repeated calls produce no duplicate rows.
 * Carry-forward (Rule 10) extends validity of an unused prior sub-block entitlement;
 * it never creates an extra entitlement row.
 */
@Service
public class LtcEntitlementService {

    public static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    private final EmployeeRepository employeeRepository;
    private final LtcEntitlementLedgerRepository entitlementRepository;
    private final LtcEligibilityService eligibilityService;
    private final LtcGovtNotificationRepository govtNotificationRepository;
    private final AuditLogRepository auditLogRepository;

    private Clock clock = Clock.system(IST);

    public LtcEntitlementService(
            EmployeeRepository employeeRepository,
            LtcEntitlementLedgerRepository entitlementRepository,
            LtcEligibilityService eligibilityService,
            LtcGovtNotificationRepository govtNotificationRepository,
            AuditLogRepository auditLogRepository) {
        this.employeeRepository = employeeRepository;
        this.entitlementRepository = entitlementRepository;
        this.eligibilityService = eligibilityService;
        this.govtNotificationRepository = govtNotificationRepository;
        this.auditLogRepository = auditLogRepository;
    }

    public void setClock(Clock clock) { this.clock = clock; }

    /**
     * Generates or refreshes the entitlement ledger for an employee as of the given IST date.
     * Idempotent: repeated calls do not create duplicate rows.
     * POLICY_UNRESOLVED from LTC-1 → generates nothing (returns "POLICY_UNRESOLVED").
     *
     * @return summary of the employee's full entitlement ledger after refresh
     */
    @Transactional
    public LtcEntitlementSummary generateOrRefresh(Long employeeId, LocalDate asOf) {
        Instant now = Instant.now(clock);

        Employee employee = employeeRepository.findById(employeeId)
                .orElseThrow(() -> new BusinessRuleViolationException(
                        "Employee not found: " + employeeId));

        LtcEligibilityResult eligibility = eligibilityService.evaluate(employeeId, asOf, null);

        if (eligibility.decision() == LtcEligibilityDecision.POLICY_UNRESOLVED) {
            // Expire stale entitlements before returning — even if policy is unresolved
            expireStaleEntitlements(employeeId, asOf, now);
            return buildSummary(employeeId);
        }

        if (eligibility.decision() == LtcEligibilityDecision.INELIGIBLE) {
            expireStaleEntitlements(employeeId, asOf, now);
            return buildSummary(employeeId);
        }

        LtcBlockContext ctx = eligibility.blockContext();
        if (ctx == null) {
            expireStaleEntitlements(employeeId, asOf, now);
            return buildSummary(employeeId);
        }

        if ("FRESH_RECRUIT".equals(ctx.regime())) {
            generateFreshRecruitEntitlements(employee, ctx, eligibility, asOf, now);
        } else {
            generateOrdinaryEntitlements(employee, ctx, eligibility, asOf, now);
        }

        applyGovtExtensions(employee, asOf, now);
        expireStaleEntitlements(employeeId, asOf, now);
        return buildSummary(employeeId);
    }

    /**
     * Generic Home Town metropolitan-area gate for entitlement generation: returns true when the
     * employee's resolved Home Town is classified as excluded, in which case the caller must NOT
     * generate a HOME_TOWN entitlement row for this occasion/sub-block. Never generates
     * ANYWHERE_IN_INDIA rows in substitution — that would be inventing a policy outcome.
     */
    private boolean isHomeTownExcluded(LtcEligibilityResult eligibility, LocalDate asOf) {
        var classification = eligibilityService.classifyHomeTownMetro(eligibility.resolvedHomeTown(), asOf);
        return classification.excluded();
    }

    // ---- Fresh-recruit generation ------------------------------------------------

    private void generateFreshRecruitEntitlements(
            Employee employee, LtcBlockContext ctx,
            LtcEligibilityResult eligibility, LocalDate asOf, Instant now) {

        // Generate for service years 1 through current service year
        int currentYear = ctx.freshRecruitServiceYear();
        LocalDate doj = employee.getDateOfJoining();

        for (int sy = 1; sy <= currentYear; sy++) {
            String key = employee.getId() + ":FR:" + sy;
            if (entitlementRepository.findByGenerationKey(key).isPresent()) {
                continue; // idempotent
            }
            String occasionType = determineFreshRecruitOccasion(sy, eligibility);
            if ("HOME_TOWN".equals(occasionType) && isHomeTownExcluded(eligibility, asOf)) {
                continue; // Home Town LTC not generated for an excluded metropolitan-area Home Town
            }
            LocalDate start = doj.plusYears(sy - 1L);
            LocalDate end = doj.plusYears(sy).minusDays(1);

            LtcEntitlementLedger entry = new LtcEntitlementLedger();
            entry.setEmployee(employee);
            entry.setRegime("FRESH_RECRUIT");
            entry.setEntitlementType(occasionType);
            entry.setFreshRecruitServiceYear(sy);
            entry.setOriginalValidityStart(start);
            entry.setOriginalValidityEnd(end);
            entry.setCarryForward(false);
            entry.setGenerationKey(key);
            entry.setGeneratedAt(now);
            entry.setLtc1EvaluationId(null); // eligibility not stored for FR sub-years
            // Fresh recruits: no carry-forward per DoPT; annual entitlements lapse
            entry.setStatus(LtcEntitlementStatus.AVAILABLE);
            try {
                entitlementRepository.save(entry);
            } catch (DataIntegrityViolationException ignored) {
                // race: another thread inserted same key; ignore
            }
        }
    }

    private String determineFreshRecruitOccasion(int serviceYear, LtcEligibilityResult eligibility) {
        // AII years are 4 and 8 (per DoPT FAQ 31011/7/2013-Estt.(A-IV) dated 26-09-2014)
        // For the current service year use the eligibility result; for past years use fixed rule
        if (serviceYear == 4 || serviceYear == 8) return "ANYWHERE_IN_INDIA";
        return "HOME_TOWN";
    }

    // ---- Ordinary generation ----------------------------------------------------

    private void generateOrdinaryEntitlements(
            Employee employee, LtcBlockContext ctx,
            LtcEligibilityResult eligibility, LocalDate asOf, Instant now) {

        int blockStart = ctx.blockStartYear();
        int blockEnd = ctx.blockEndYear();

        // Sub-block 1 of current block → HOME_TOWN
        int sb1Start = blockStart;
        int sb1End = blockStart + 1;
        // Sub-block 2 of current block → ANYWHERE_IN_INDIA
        int sb2Start = blockStart + 2;
        int sb2End = blockEnd;

        ensureOrdinaryEntry(employee, blockStart, blockEnd, sb1Start, sb1End,
                "HOME_TOWN", eligibility, asOf, now);
        ensureOrdinaryEntry(employee, blockStart, blockEnd, sb2Start, sb2End,
                "ANYWHERE_IN_INDIA", eligibility, asOf, now);

        // Process carry-forward for carry-forward policy (if present)
        var cfPolicy = eligibility.carryForwardPolicy();
        if (cfPolicy != null && cfPolicy.permitted()) {
            // Current block's sub-block 1: apply carry-forward if eval date is past sub-block 1 end
            processCarryForward(employee.getId(), sb1Start, sb1End, "HOME_TOWN",
                    cfPolicy, asOf, now);

            // Previous block: both sub-blocks may have unused carry-forward entitlements
            int prevBlockStart = blockStart - 4;
            processCarryForward(employee.getId(), prevBlockStart, prevBlockStart + 1,
                    "HOME_TOWN", cfPolicy, asOf, now);
            processCarryForward(employee.getId(), prevBlockStart + 2, prevBlockStart + 3,
                    "ANYWHERE_IN_INDIA", cfPolicy, asOf, now);
        }
    }

    private void ensureOrdinaryEntry(
            Employee employee, int blockStart, int blockEnd,
            int sbStart, int sbEnd, String type,
            LtcEligibilityResult eligibility, LocalDate asOf, Instant now) {

        String key = employee.getId() + ":ORD:" + sbStart + ":" + type;
        if (entitlementRepository.findByGenerationKey(key).isPresent()) {
            return; // idempotent
        }
        if ("HOME_TOWN".equals(type) && isHomeTownExcluded(eligibility, asOf)) {
            return; // Home Town LTC not generated for an excluded metropolitan-area Home Town
        }
        LtcEntitlementLedger entry = new LtcEntitlementLedger();
        entry.setEmployee(employee);
        entry.setRegime("ORDINARY");
        entry.setEntitlementType(type);
        entry.setBlockStartYear(blockStart);
        entry.setBlockEndYear(blockEnd);
        entry.setSubBlockStartYear(sbStart);
        entry.setSubBlockEndYear(sbEnd);
        entry.setOriginalValidityStart(LocalDate.of(sbStart, 1, 1));
        entry.setOriginalValidityEnd(LocalDate.of(sbEnd, 12, 31));
        entry.setCarryForward(false);
        entry.setGenerationKey(key);
        entry.setGeneratedAt(now);
        entry.setStatus(LtcEntitlementStatus.AVAILABLE);
        try {
            entitlementRepository.save(entry);
        } catch (DataIntegrityViolationException ignored) {
            // race: another thread inserted same key; ignore
        }
    }

    /**
     * Extends an AVAILABLE prior sub-block entitlement with carry-forward validity.
     * Never creates a new row. If the entitlement doesn't exist or isn't AVAILABLE: no-op.
     * Carry-forward does NOT create extra entitlement (spec requirement).
     */
    private void processCarryForward(
            Long employeeId, int sbStart, int sbEnd, String type,
            LtcEligibilityResult.CarryForwardPolicyContext cfPolicy,
            LocalDate asOf, Instant now) {

        String key = employeeId + ":ORD:" + sbStart + ":" + type;
        Optional<LtcEntitlementLedger> opt = entitlementRepository.findByGenerationKey(key);
        if (opt.isEmpty()) return;

        LtcEntitlementLedger e = opt.get();
        if (e.getStatus() != LtcEntitlementStatus.AVAILABLE) return;
        if (e.isCarryForward()) return; // already processed

        // Carry-forward applies when the sub-block original validity has ended
        if (!asOf.isAfter(e.getOriginalValidityEnd())) return;

        // Extend validity by the permitted duration from LTC-1 carry-forward policy
        LocalDate cfEnd = e.getOriginalValidityEnd()
                .plusYears(cfPolicy.permittedDurationCalendarYears());
        e.setCarryForward(true);
        e.setCarryForwardValidityEnd(cfEnd);
        e.setLtc1CarryForwardRuleCode(cfPolicy.ruleCode());
        e.setLtc1CarryForwardRuleVersion(cfPolicy.ruleVersion());
        entitlementRepository.save(e);
    }

    // ---- Government extension ----------------------------------------------------

    /**
     * Applies APPROVED Government extension/relaxation notifications (ltc_govt_notifications,
     * LTC-9 register) to the employee's ORDINARY entitlement rows whose block matches the
     * notification's affected block. This is DISTINCT from ordinary Rule-10 carry-forward
     * (processCarryForward): a Government notification can extend validity further than, or
     * independently of, the ordinary 1-year carry-forward, and never creates additional
     * entitlement or alters the original block identity/dates — only the derived effective
     * validity end.
     *
     * <p>Only applies to rows currently AVAILABLE or EXPIRED (self-heals a row wrongly expired
     * before this wiring existed, or before the notification was approved). Never touches
     * RESERVED, CONSUMED or UNAVAILABLE — an HR administrative UNAVAILABLE decision is never
     * silently overridden by a Government notification.
     */
    private void applyGovtExtensions(Employee employee, LocalDate asOf, Instant now) {
        List<LtcGovtNotification> notifications = govtNotificationRepository.findEffectiveApproved(asOf);
        if (notifications.isEmpty()) return;

        List<LtcEntitlementLedger> rows =
                entitlementRepository.findByEmployee_IdOrderByOriginalValidityStartAsc(employee.getId());

        for (LtcGovtNotification notif : notifications) {
            if (notif.getAffectedBlockStartYear() == null || notif.getAffectedBlockEndYear() == null
                    || notif.getExtendedUntilDate() == null) {
                continue; // notification does not carry a structured block/validity extension
            }
            for (LtcEntitlementLedger row : rows) {
                if (row.getStatus() != LtcEntitlementStatus.AVAILABLE
                        && row.getStatus() != LtcEntitlementStatus.EXPIRED) {
                    continue;
                }
                if (!"ORDINARY".equals(row.getRegime())) continue;
                if (!notif.getAffectedBlockStartYear().equals(row.getBlockStartYear())
                        || !notif.getAffectedBlockEndYear().equals(row.getBlockEndYear())) {
                    continue;
                }
                if (!notif.getExtendedUntilDate().isAfter(row.getOriginalValidityEnd())) {
                    continue; // extension must actually extend beyond the original end
                }
                LocalDate currentBest = row.getGovtExtensionValidityEnd();
                if (currentBest != null && !notif.getExtendedUntilDate().isAfter(currentBest)) {
                    continue; // already extended at least this far by an earlier notification
                }

                row.setGovtExtensionValidityEnd(notif.getExtendedUntilDate());
                row.setGovtExtensionNotificationRef(notif.getNotificationRef());

                if (row.getStatus() == LtcEntitlementStatus.EXPIRED
                        && !asOf.isAfter(notif.getExtendedUntilDate())) {
                    // Self-heal: this row was expired before the lawful extension was wired in/approved.
                    row.setStatus(LtcEntitlementStatus.AVAILABLE);
                    row.setExpiredAt(null);
                }
                entitlementRepository.save(row);
            }
        }
    }

    // ---- Expiry -----------------------------------------------------------------

    private void expireStaleEntitlements(Long employeeId, LocalDate asOf, Instant now) {
        List<LtcEntitlementLedger> expirable =
                entitlementRepository.findExpirableEntitlements(employeeId, asOf, LtcEntitlementStatus.AVAILABLE);
        for (LtcEntitlementLedger e : expirable) {
            e.setStatus(LtcEntitlementStatus.EXPIRED);
            e.setExpiredAt(now);
            entitlementRepository.save(e);
        }
    }

    // ---- Reserve / Release ------------------------------------------------------

    /**
     * Atomically transitions an AVAILABLE entitlement to RESERVED.
     * Fails if: not found, not AVAILABLE, validity expired, or optimistic lock conflict.
     */
    @Transactional
    public LtcEntitlementLedger reserve(Long entitlementId, LocalDate asOf) {
        LtcEntitlementLedger e = entitlementRepository.findByIdForUpdate(entitlementId)
                .orElseThrow(() -> new BusinessRuleViolationException(
                        "Entitlement not found: " + entitlementId));

        if (e.getStatus() != LtcEntitlementStatus.AVAILABLE) {
            throw new BusinessRuleViolationException(
                    "Entitlement " + entitlementId + " is not AVAILABLE (current: " + e.getStatus() + ")");
        }
        if (asOf.isAfter(e.effectiveValidityEnd())) {
            throw new BusinessRuleViolationException(
                    "Entitlement " + entitlementId + " validity expired on " + e.effectiveValidityEnd());
        }

        e.setStatus(LtcEntitlementStatus.RESERVED);
        e.setReservedAt(Instant.now(clock));
        return entitlementRepository.save(e);
    }

    /**
     * Releases a RESERVED entitlement back to AVAILABLE.
     */
    @Transactional
    public LtcEntitlementLedger release(Long entitlementId) {
        LtcEntitlementLedger e = entitlementRepository.findByIdForUpdate(entitlementId)
                .orElseThrow(() -> new BusinessRuleViolationException(
                        "Entitlement not found: " + entitlementId));

        if (e.getStatus() != LtcEntitlementStatus.RESERVED) {
            throw new BusinessRuleViolationException(
                    "Entitlement " + entitlementId + " is not RESERVED (current: " + e.getStatus() + ")");
        }

        e.setStatus(LtcEntitlementStatus.AVAILABLE);
        e.setReservedAt(null);
        return entitlementRepository.save(e);
    }

    // ---- HR administrative: Mark Unavailable / Restore --------------------------

    /**
     * Administratively disables an AVAILABLE entitlement: AVAILABLE → UNAVAILABLE.
     * Reason is mandatory. The row and its full history are retained — this is never a delete.
     * Rejects RESERVED, CONSUMED, EXPIRED and already-UNAVAILABLE rows.
     */
    @Transactional
    public LtcEntitlementLedger markUnavailable(Long entitlementId, String reason) {
        requireReason(reason);
        LtcEntitlementLedger e = entitlementRepository.findByIdForUpdate(entitlementId)
                .orElseThrow(() -> new BusinessRuleViolationException(
                        "Entitlement not found: " + entitlementId));

        if (e.getStatus() != LtcEntitlementStatus.AVAILABLE) {
            throw new BusinessRuleViolationException(
                    "Entitlement " + entitlementId + " is not AVAILABLE (current: " + e.getStatus()
                            + "); only an AVAILABLE entitlement can be marked unavailable.");
        }

        e.setStatus(LtcEntitlementStatus.UNAVAILABLE);
        e.setUnavailableAt(Instant.now(clock));
        e.setLastStatusChangeReason(reason.strip());
        return entitlementRepository.save(e);
    }

    /**
     * Restores a manually UNAVAILABLE entitlement: UNAVAILABLE → AVAILABLE. Reason is mandatory.
     * Before restoration, fully revalidates lawfulness: employee eligibility, effective validity
     * (original + ordinary carry-forward + Government extension), and — for a HOME_TOWN
     * entitlement — Home Town metropolitan-area eligibility. Never blindly restores based on the
     * GUI action alone; rejects with a friendly reason if currently unlawful.
     */
    @Transactional
    public LtcEntitlementLedger restoreAvailability(Long entitlementId, String reason, LocalDate asOf) {
        requireReason(reason);
        LtcEntitlementLedger e = entitlementRepository.findByIdForUpdate(entitlementId)
                .orElseThrow(() -> new BusinessRuleViolationException(
                        "Entitlement not found: " + entitlementId));

        if (e.getStatus() != LtcEntitlementStatus.UNAVAILABLE) {
            throw new BusinessRuleViolationException(
                    "Entitlement " + entitlementId + " is not UNAVAILABLE (current: " + e.getStatus()
                            + "); only an UNAVAILABLE entitlement can be restored.");
        }

        Long employeeId = e.getEmployee().getId();
        LtcEligibilityResult eligibility = eligibilityService.evaluate(employeeId, asOf, null);
        if (eligibility.decision() != LtcEligibilityDecision.ELIGIBLE) {
            throw new BusinessRuleViolationException(
                    "Cannot restore: employee is not currently LTC-eligible (" + eligibility.decision() + ").");
        }
        if (asOf.isAfter(e.effectiveValidityEnd())) {
            throw new BusinessRuleViolationException(
                    "Cannot restore: entitlement validity has lawfully ended on " + e.effectiveValidityEnd() + ".");
        }
        if ("HOME_TOWN".equals(e.getEntitlementType())
                && isHomeTownExcluded(eligibility, asOf)) {
            throw new BusinessRuleViolationException(
                    "Cannot restore: Home Town LTC is not eligible for this employee's declared Home Town.");
        }

        e.setStatus(LtcEntitlementStatus.AVAILABLE);
        e.setRestoredAt(Instant.now(clock));
        e.setLastStatusChangeReason(reason.strip());
        return entitlementRepository.save(e);
    }

    private void requireReason(String reason) {
        if (reason == null || reason.isBlank()) {
            throw new BusinessRuleViolationException("A reason is required for this action.");
        }
    }

    /**
     * Chronological status-change history for one entitlement row, reusing the existing generic
     * audit_logs framework (LtcEntitlementLedger is Auditable) rather than a bespoke history table.
     */
    @Transactional(readOnly = true)
    public List<LtcEntitlementHistoryEntry> getHistory(Long entitlementId) {
        return auditLogRepository
                .findByEntityNameAndEntityIdOrderByCreatedAtAsc("LtcEntitlementLedger", entitlementId)
                .stream()
                .map(LtcEntitlementHistoryEntry::from)
                .toList();
    }

    // ---- Summary ----------------------------------------------------------------

    @Transactional(readOnly = true)
    public LtcEntitlementSummary buildSummary(Long employeeId) {
        List<LtcEntitlementLedger> all =
                entitlementRepository.findByEmployee_IdOrderByOriginalValidityStartAsc(employeeId);

        int available = 0, reserved = 0, consumed = 0, expired = 0, unavailable = 0;
        List<EntitlementRow> rows = new ArrayList<>();

        for (LtcEntitlementLedger e : all) {
            switch (e.getStatus()) {
                case AVAILABLE   -> available++;
                case RESERVED    -> reserved++;
                case CONSUMED    -> consumed++;
                case EXPIRED     -> expired++;
                case UNAVAILABLE -> unavailable++;
            }
            rows.add(new EntitlementRow(
                    e.getId(), e.getRegime(), e.getEntitlementType(),
                    e.getBlockStartYear(), e.getBlockEndYear(),
                    e.getSubBlockStartYear(), e.getSubBlockEndYear(),
                    e.getFreshRecruitServiceYear(),
                    e.getOriginalValidityStart(), e.getOriginalValidityEnd(),
                    e.isCarryForward(), e.getCarryForwardValidityEnd(),
                    e.getLtc1CarryForwardRuleCode(), e.getLtc1CarryForwardRuleVersion(),
                    e.getGovtExtensionNotificationRef(), e.getGovtExtensionValidityEnd(),
                    e.effectiveValidityEnd(),
                    e.getStatus().name(), e.getLastStatusChangeReason(),
                    e.getGeneratedAt(), e.getReservedAt(), e.getConsumedAt(), e.getExpiredAt(),
                    e.getUnavailableAt(), e.getRestoredAt()
            ));
        }
        return new LtcEntitlementSummary(employeeId, available, reserved, consumed, expired, unavailable, rows);
    }

    @Transactional(readOnly = true)
    public LtcEntitlementLedger getEntitlement(Long entitlementId) {
        return entitlementRepository.findById(entitlementId)
                .orElseThrow(() -> new BusinessRuleViolationException(
                        "Entitlement not found: " + entitlementId));
    }
}
