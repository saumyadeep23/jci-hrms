package in.gov.jci.hrms.entity;

/**
 * Leave balance reconciliation state machine:
 * LEGACY → RECONCILIATION_REQUIRED → VERIFIED → UNIFIED_ACTIVE
 *
 * LEGACY: historical employee identified, no reconciliation started.
 * RECONCILIATION_REQUIRED: source data loaded but unresolved/uncertified.
 * VERIFIED: authorized HR has reconciled and certified the take-on values.
 * UNIFIED_ACTIVE: verified opening has been activated in unified Leave ledger.
 */
public enum LeaveReconciliationStatus {
    LEGACY,
    RECONCILIATION_REQUIRED,
    VERIFIED,
    UNIFIED_ACTIVE
}
