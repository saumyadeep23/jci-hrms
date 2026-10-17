package in.gov.jci.hrms.entity;

/** CONSUMED is terminal and immutable (V239 DB trigger backs this). */
public enum ChallengeStatus {
    ISSUED,
    CONSUMED,
    EXPIRED,
    FAILED
}
