package in.gov.jci.hrms.entity;

/**
 * NOT_ATTEMPTED until extraction is invoked; UNAVAILABLE is the only reachable terminal state while
 * no extraction vendor is wired (see {@link in.gov.jci.hrms.service.MedicalDocumentExtractionProvider}).
 * EXTRACTED/LOW_CONFIDENCE are reserved for a future real provider and must never be set by the
 * fail-closed default.
 */
public enum MedicalDocumentExtractionStatus {
    NOT_ATTEMPTED,
    UNAVAILABLE,
    EXTRACTED,
    LOW_CONFIDENCE
}
