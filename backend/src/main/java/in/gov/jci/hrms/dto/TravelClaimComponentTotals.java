package in.gov.jci.hrms.dto;

import java.math.BigDecimal;

/**
 * Each component total is null when nothing in that category was computable (not zero - a null
 * total is "unknown/pending," a zero total is "resolved to no amount"). {@code grandTotal} sums only
 * the non-null components; it is never forced to null just because one component is deferred/gapped.
 */
public record TravelClaimComponentTotals(
        BigDecimal journeyTotal,
        BigDecimal roadTotal,
        BigDecimal localTourTotal,
        BigDecimal accommodationTotal,
        BigDecimal daTotal,
        BigDecimal grandTotal
) {}
