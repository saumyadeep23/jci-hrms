package in.gov.jci.hrms.entity;

/** HR-Bill-side lifecycle of an {@link ArrearBillBatch}. Financial authorization/payment happens per-line, on the ClaimSupplementaryBill each line routes to once HR_FINALIZED. */
public enum ArrearBillBatchStatus {
    DRAFT,
    HR_VERIFIED,
    HR_FINALIZED,
    ROUTED,
    REJECTED,
    CANCELLED
}
