package in.gov.jci.hrms.dto;

/**
 * confirmRerun/reason are required only when the batch is already CALCULATED - recomputing it is a
 * rerun, and this is what stops a delayed retry of the original (no-confirm) request from silently
 * becoming a genuine rerun. idempotencyKey is optional - a retried request carrying the same key
 * against an already-resolved attempt for this batch returns that attempt's outcome unchanged.
 */
public record CalculateBatchRequest(boolean confirmRerun, String reason, String idempotencyKey) {
}
