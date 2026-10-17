package in.gov.jci.hrms.entity;

import in.gov.jci.hrms.audit.Auditable;
import in.gov.jci.hrms.audit.AuditableEntityListener;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Persistent LTC entitlement record.
 * One row per 2-year sub-block (ordinary) or fresh-recruit service year.
 * Transitions: AVAILABLE → RESERVED → CONSUMED; AVAILABLE → EXPIRED; AVAILABLE ↔ UNAVAILABLE (HR administrative).
 */
@Entity
@Table(name = "ltc_entitlement_ledger")
@EntityListeners(AuditableEntityListener.class)
public class LtcEntitlementLedger implements Auditable {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "employee_id", nullable = false)
    private Employee employee;

    @Column(name = "regime", nullable = false, length = 20)
    private String regime;

    @Column(name = "entitlement_type", nullable = false, length = 30)
    private String entitlementType;

    @Column(name = "block_start_year")
    private Integer blockStartYear;

    @Column(name = "block_end_year")
    private Integer blockEndYear;

    @Column(name = "sub_block_start_year")
    private Integer subBlockStartYear;

    @Column(name = "sub_block_end_year")
    private Integer subBlockEndYear;

    @Column(name = "fresh_recruit_service_year")
    private Integer freshRecruitServiceYear;

    @Column(name = "original_validity_start", nullable = false)
    private LocalDate originalValidityStart;

    @Column(name = "original_validity_end", nullable = false)
    private LocalDate originalValidityEnd;

    @Column(name = "is_carry_forward", nullable = false)
    private boolean carryForward = false;

    @Column(name = "carry_forward_validity_end")
    private LocalDate carryForwardValidityEnd;

    @Column(name = "ltc1_carry_forward_rule_code", length = 60)
    private String ltc1CarryForwardRuleCode;

    @Column(name = "ltc1_carry_forward_rule_version")
    private Integer ltc1CarryForwardRuleVersion;

    @Column(name = "ltc1_evaluation_id")
    private Long ltc1EvaluationId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 15)
    private LtcEntitlementStatus status = LtcEntitlementStatus.AVAILABLE;

    @Column(name = "generation_key", nullable = false)
    private String generationKey;

    @Column(name = "generated_at", nullable = false)
    private Instant generatedAt;

    @Column(name = "reserved_at")
    private Instant reservedAt;

    @Column(name = "consumed_at")
    private Instant consumedAt;

    @Column(name = "expired_at")
    private Instant expiredAt;

    /** Government notification ref (ltc_govt_notifications.notification_ref) that extended validity, if any. */
    @Column(name = "govt_extension_notification_ref", length = 60)
    private String govtExtensionNotificationRef;

    /** Effective validity end granted by an APPROVED Government notification; distinct from ordinary carry-forward. */
    @Column(name = "govt_extension_validity_end")
    private LocalDate govtExtensionValidityEnd;

    @Column(name = "unavailable_at")
    private Instant unavailableAt;

    @Column(name = "restored_at")
    private Instant restoredAt;

    /** Reason for the most recent HR administrative status change (Mark Unavailable / Restore). */
    @Column(name = "last_status_change_reason", length = 500)
    private String lastStatusChangeReason;

    @Version
    @Column(name = "version", nullable = false)
    private Long version = 0L;

    public LtcEntitlementLedger() {}

    // ---- Getters and setters ----

    public Long getId() { return id; }

    public Employee getEmployee() { return employee; }
    public void setEmployee(Employee employee) { this.employee = employee; }

    public String getRegime() { return regime; }
    public void setRegime(String regime) { this.regime = regime; }

    public String getEntitlementType() { return entitlementType; }
    public void setEntitlementType(String entitlementType) { this.entitlementType = entitlementType; }

    public Integer getBlockStartYear() { return blockStartYear; }
    public void setBlockStartYear(Integer blockStartYear) { this.blockStartYear = blockStartYear; }

    public Integer getBlockEndYear() { return blockEndYear; }
    public void setBlockEndYear(Integer blockEndYear) { this.blockEndYear = blockEndYear; }

    public Integer getSubBlockStartYear() { return subBlockStartYear; }
    public void setSubBlockStartYear(Integer subBlockStartYear) { this.subBlockStartYear = subBlockStartYear; }

    public Integer getSubBlockEndYear() { return subBlockEndYear; }
    public void setSubBlockEndYear(Integer subBlockEndYear) { this.subBlockEndYear = subBlockEndYear; }

    public Integer getFreshRecruitServiceYear() { return freshRecruitServiceYear; }
    public void setFreshRecruitServiceYear(Integer freshRecruitServiceYear) {
        this.freshRecruitServiceYear = freshRecruitServiceYear;
    }

    public LocalDate getOriginalValidityStart() { return originalValidityStart; }
    public void setOriginalValidityStart(LocalDate originalValidityStart) {
        this.originalValidityStart = originalValidityStart;
    }

    public LocalDate getOriginalValidityEnd() { return originalValidityEnd; }
    public void setOriginalValidityEnd(LocalDate originalValidityEnd) {
        this.originalValidityEnd = originalValidityEnd;
    }

    public boolean isCarryForward() { return carryForward; }
    public void setCarryForward(boolean carryForward) { this.carryForward = carryForward; }

    public LocalDate getCarryForwardValidityEnd() { return carryForwardValidityEnd; }
    public void setCarryForwardValidityEnd(LocalDate carryForwardValidityEnd) {
        this.carryForwardValidityEnd = carryForwardValidityEnd;
    }

    public String getLtc1CarryForwardRuleCode() { return ltc1CarryForwardRuleCode; }
    public void setLtc1CarryForwardRuleCode(String ltc1CarryForwardRuleCode) {
        this.ltc1CarryForwardRuleCode = ltc1CarryForwardRuleCode;
    }

    public Integer getLtc1CarryForwardRuleVersion() { return ltc1CarryForwardRuleVersion; }
    public void setLtc1CarryForwardRuleVersion(Integer ltc1CarryForwardRuleVersion) {
        this.ltc1CarryForwardRuleVersion = ltc1CarryForwardRuleVersion;
    }

    public Long getLtc1EvaluationId() { return ltc1EvaluationId; }
    public void setLtc1EvaluationId(Long ltc1EvaluationId) { this.ltc1EvaluationId = ltc1EvaluationId; }

    public LtcEntitlementStatus getStatus() { return status; }
    public void setStatus(LtcEntitlementStatus status) { this.status = status; }

    public String getGenerationKey() { return generationKey; }
    public void setGenerationKey(String generationKey) { this.generationKey = generationKey; }

    public Instant getGeneratedAt() { return generatedAt; }
    public void setGeneratedAt(Instant generatedAt) { this.generatedAt = generatedAt; }

    public Instant getReservedAt() { return reservedAt; }
    public void setReservedAt(Instant reservedAt) { this.reservedAt = reservedAt; }

    public Instant getConsumedAt() { return consumedAt; }
    public void setConsumedAt(Instant consumedAt) { this.consumedAt = consumedAt; }

    public Instant getExpiredAt() { return expiredAt; }
    public void setExpiredAt(Instant expiredAt) { this.expiredAt = expiredAt; }

    public Long getVersion() { return version; }

    public String getGovtExtensionNotificationRef() { return govtExtensionNotificationRef; }
    public void setGovtExtensionNotificationRef(String govtExtensionNotificationRef) {
        this.govtExtensionNotificationRef = govtExtensionNotificationRef;
    }

    public LocalDate getGovtExtensionValidityEnd() { return govtExtensionValidityEnd; }
    public void setGovtExtensionValidityEnd(LocalDate govtExtensionValidityEnd) {
        this.govtExtensionValidityEnd = govtExtensionValidityEnd;
    }

    public Instant getUnavailableAt() { return unavailableAt; }
    public void setUnavailableAt(Instant unavailableAt) { this.unavailableAt = unavailableAt; }

    public Instant getRestoredAt() { return restoredAt; }
    public void setRestoredAt(Instant restoredAt) { this.restoredAt = restoredAt; }

    public String getLastStatusChangeReason() { return lastStatusChangeReason; }
    public void setLastStatusChangeReason(String lastStatusChangeReason) {
        this.lastStatusChangeReason = lastStatusChangeReason;
    }

    /**
     * Effective end of validity: the later of ordinary carry-forward and Government extension
     * dates (either may be null), else the original sub-block/service-year end. Extension never
     * alters the original block identity or dates — only this derived effective end.
     */
    public LocalDate effectiveValidityEnd() {
        LocalDate effective = originalValidityEnd;
        if (carryForwardValidityEnd != null && carryForwardValidityEnd.isAfter(effective)) {
            effective = carryForwardValidityEnd;
        }
        if (govtExtensionValidityEnd != null && govtExtensionValidityEnd.isAfter(effective)) {
            effective = govtExtensionValidityEnd;
        }
        return effective;
    }

    @Override
    public String auditEntityName() { return "LtcEntitlementLedger"; }

    @Override
    public Long auditEntityId() { return id; }

    @Override
    public Map<String, Object> auditSnapshot() {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("employeeId", employee != null ? employee.getId() : null);
        snapshot.put("regime", regime);
        snapshot.put("entitlementType", entitlementType);
        snapshot.put("blockStartYear", blockStartYear);
        snapshot.put("blockEndYear", blockEndYear);
        snapshot.put("subBlockStartYear", subBlockStartYear);
        snapshot.put("subBlockEndYear", subBlockEndYear);
        snapshot.put("freshRecruitServiceYear", freshRecruitServiceYear);
        snapshot.put("status", status);
        snapshot.put("carryForwardValidityEnd", carryForwardValidityEnd);
        snapshot.put("govtExtensionNotificationRef", govtExtensionNotificationRef);
        snapshot.put("govtExtensionValidityEnd", govtExtensionValidityEnd);
        snapshot.put("lastStatusChangeReason", lastStatusChangeReason);
        return snapshot;
    }
}
