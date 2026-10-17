package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.MobilePunch;

/** Stable outcome of one punch: ACCEPTED, DUPLICATE_IGNORED (an idempotent replay / same-window repeat - the ORIGINAL punch is returned) or REJECTED (evidence kept, never counted). */
public record PunchOutcome(Status status, String code, MobilePunch punch) {

    public enum Status { ACCEPTED, DUPLICATE_IGNORED, REJECTED }

    public static PunchOutcome accepted(MobilePunch p) {
        return new PunchOutcome(Status.ACCEPTED, "ACCEPTED", p);
    }

    public static PunchOutcome duplicate(MobilePunch original, String code) {
        return new PunchOutcome(Status.DUPLICATE_IGNORED, code, original);
    }

    public static PunchOutcome rejected(MobilePunch evidence, String code) {
        return new PunchOutcome(Status.REJECTED, code, evidence);
    }
}
