package in.gov.jci.hrms.entity;

import java.math.BigDecimal;

/**
 * The two-value disability percentage band captured on Employee Onboarding and Edit Employee (V146). Distinct from the older
 * five-band {@link DisabilityPercentageBand}, which stays as the reporting band derived from a historical certified percentage.
 *
 * <p>The band is the authoritative input; Double TA eligibility is DERIVED from it server-side and is never editable:
 * {@code BELOW_40 -> not eligible}, {@code AT_LEAST_40 -> eligible}.
 */
public enum DisabilityBand {
    BELOW_40("Below 40%", false),
    AT_LEAST_40("40% and above", true);

    private static final BigDecimal FORTY = new BigDecimal("40");

    private final String label;
    private final boolean doubleTaEligible;

    DisabilityBand(String label, boolean doubleTaEligible) {
        this.label = label;
        this.doubleTaEligible = doubleTaEligible;
    }

    public String getLabel() {
        return label;
    }

    public boolean isDoubleTaEligible() {
        return doubleTaEligible;
    }

    /** Non-destructive derivation for records that only carry a certified percentage: 0, 1, 39 -> BELOW_40; 40, 100 -> AT_LEAST_40. Null in, null out. */
    public static DisabilityBand fromPercentage(BigDecimal percentage) {
        if (percentage == null) return null;
        if (percentage.compareTo(BigDecimal.ZERO) < 0 || percentage.compareTo(new BigDecimal("100")) > 0) {
            throw new IllegalArgumentException("Disability percentage out of range: " + percentage);
        }
        return percentage.compareTo(FORTY) >= 0 ? AT_LEAST_40 : BELOW_40;
    }
}
