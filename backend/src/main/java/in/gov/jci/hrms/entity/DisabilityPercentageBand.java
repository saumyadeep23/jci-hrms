package in.gov.jci.hrms.entity;

import java.math.BigDecimal;

/**
 * The 5 approved certified-disability-percentage bands (PIMS Personal
 * Particulars Phase 2, Spec Section 84/87). Always DERIVED from
 * EmployeeSocialProfile.disabilityPercentage - the exact certified
 * percentage is the single stored/authoritative value (Spec Section 85: "the
 * band can be calculated from the exact certified percentage... EXACT
 * PERCENTAGE = AUTHORITATIVE, BAND = DERIVED"). There is deliberately no
 * database column for this - storing it independently would let it
 * contradict the certified percentage after an edit.
 *
 * <p>A percentage below 40 (a real, valid, certified disability that simply
 * doesn't reach the benchmark bands) derives to no band at all ({@code null}
 * from {@link #forExact}) rather than being folded into PCT_40_49 - see Spec
 * Section 88 ("Do not convert 35% into 40%-49%").
 */
public enum DisabilityPercentageBand {
    PCT_40_49("40% - 49%"),
    PCT_50_59("50% - 59%"),
    PCT_60_69("60% - 69%"),
    PCT_70_79("70% - 79%"),
    PCT_80_PLUS("80% and above");

    private final String label;

    DisabilityPercentageBand(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    /** Null if percentage is null or below 40 - see this enum's own javadoc. */
    public static DisabilityPercentageBand forExact(BigDecimal percentage) {
        if (percentage == null) {
            return null;
        }
        int value = percentage.intValue();
        if (percentage.compareTo(BigDecimal.ZERO) < 0 || percentage.compareTo(new BigDecimal("100")) > 0) {
            throw new IllegalArgumentException("Disability percentage out of range: " + percentage);
        }
        if (value < 40) {
            return null;
        } else if (value <= 49) {
            return PCT_40_49;
        } else if (value <= 59) {
            return PCT_50_59;
        } else if (value <= 69) {
            return PCT_60_69;
        } else if (value <= 79) {
            return PCT_70_79;
        } else {
            return PCT_80_PLUS;
        }
    }
}
