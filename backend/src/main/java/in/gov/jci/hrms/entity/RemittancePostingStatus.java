package in.gov.jci.hrms.entity;

/**
 * Separate axis from RemittanceItemStatus: whether the downstream source write-back (ClaimSupplementaryBillService
 * .markPaid/SupplementaryDisbursementService.markPaid/CpfLedgerSyncService.disburse) has actually succeeded for
 * an item already finalized PAID. A posting failure NEVER rolls the item status back - the confirmed payment is
 * a durable fact, independent of whether posting succeeded yet (see RemittanceService's TX1/TX2 split).
 */
public enum RemittancePostingStatus {
    NOT_REQUIRED_YET,
    PENDING,
    POSTED,
    POSTING_FAILED
}
