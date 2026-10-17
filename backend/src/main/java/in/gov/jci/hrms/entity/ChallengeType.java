package in.gov.jci.hrms.entity;

/** The unpredictable cue sequence the server asks the device to perform during the live capture window (gate check #6's anti-replay/anti-still-image signal). */
public enum ChallengeType {
    BLINK,
    HEAD_TURN,
    FOLLOW_DOT
}
