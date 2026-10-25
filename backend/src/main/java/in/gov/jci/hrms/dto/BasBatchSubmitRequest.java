package in.gov.jci.hrms.dto;

/**
 * acknowledged must be true: a server-side-enforced confirmation that the preparer has reviewed
 * the submission summary (new/replacement/duplicate/unmatched/incomplete-by-disposition counts).
 * The frontend checkbox that sets this is supplementary, not the only gate.
 */
public record BasBatchSubmitRequest(Boolean acknowledged) { }
