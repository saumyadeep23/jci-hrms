package in.gov.jci.hrms.dto;

/**
 * LTC Home Town resolution result per the frozen LTC-1 rule:
 * employees.ltc_home_town (primary) → PIMS Permanent Address (fallback).
 */
public record LtcHomeTownContext(
        String resolvedHomeTown, // null when not resolvable
        String homeTownSource,   // "LTC_HOME_TOWN" | "PERMANENT_ADDRESS" | null
        boolean resolvable
) {
    public static final String SOURCE_LTC_HOME_TOWN     = "LTC_HOME_TOWN";
    public static final String SOURCE_PERMANENT_ADDRESS = "PERMANENT_ADDRESS";

    public static LtcHomeTownContext resolved(String homeTown, String source) {
        return new LtcHomeTownContext(homeTown, source, true);
    }

    public static LtcHomeTownContext missing() {
        return new LtcHomeTownContext(null, null, false);
    }
}
