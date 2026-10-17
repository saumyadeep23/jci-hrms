package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.AuditLog;

import java.time.Instant;

/**
 * One row of an LTC entitlement ledger row's status-change timeline. Reuses this app's existing
 * generic audit_logs table (LtcEntitlementLedger is Auditable) — never a bespoke history table.
 */
public record LtcEntitlementHistoryEntry(
        String action, String performedBy, Instant timestamp, String previousState, String newState) {
    public static LtcEntitlementHistoryEntry from(AuditLog log) {
        return new LtcEntitlementHistoryEntry(
                log.getAction().name(), log.getActingUsername(), log.getCreatedAt(),
                log.getBeforeState(), log.getAfterState());
    }
}
