package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.TadaRoadResolution;
import in.gov.jci.hrms.dto.TravelClaimRoadLegCalculation;
import in.gov.jci.hrms.entity.TravelClaimJourneyLeg;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;

/** Known hired fares are capped at mileage; above-ceiling actual fare requires explicit Finance approval. */
public final class TravelRoadSettlement {
    private TravelRoadSettlement() {}
    public static boolean isTaxiOrAuto(TravelClaimJourneyLeg leg) {
        return "ROAD".equals(leg.getJourneyMode()) && Set.of("TAXI", "AUTO", "CAR", "OWN_CAR").contains(
                leg.getRoadVehicleType() == null ? "" : leg.getRoadVehicleType());
    }
    public record ActualOption(Long legId, int sequenceNo, String vehicleType, BigDecimal ceilingAmount,
                               BigDecimal claimedAmount, boolean requested, boolean billProvided, BigDecimal baselineAmount) {
        public ActualOption(Long legId, int sequenceNo, String vehicleType, BigDecimal ceilingAmount,
                            BigDecimal claimedAmount, boolean requested, boolean billProvided) {
            this(legId, sequenceNo, vehicleType, ceilingAmount, claimedAmount, requested, billProvided,
                    claimedAmount == null || ceilingAmount == null ? ceilingAmount : claimedAmount.min(ceilingAmount));
        }
    }

    public static String fingerprint(List<TravelClaimJourneyLeg> legs, java.util.function.Predicate<TravelClaimJourneyLeg> hasBill) {
        String facts = "lower-actual-v2|" + legs.stream().filter(TravelRoadSettlement::isTaxiOrAuto)
                .sorted(Comparator.comparingInt(TravelClaimJourneyLeg::getSequenceNo))
                .map(l -> List.of(String.valueOf(l.getId()), String.valueOf(l.getDepartureDate()), String.valueOf(l.getRoadVehicleType()),
                        String.valueOf(l.getDistanceKm() == null ? null : l.getDistanceKm().stripTrailingZeros()),
                        String.valueOf(l.getFareAmount() == null ? null : l.getFareAmount().stripTrailingZeros()),
                        String.valueOf(l.isOfficeArranged()), String.valueOf(l.isSelfVehicleMileageClaim()),
                        String.valueOf(l.isActualFareClaim()), String.valueOf(!l.isSelfVehicleMileageClaim() && !"OWN_CAR".equals(l.getRoadVehicleType()) && hasBill.test(l))).toString())
                .collect(java.util.stream.Collectors.joining("|"));
        try { return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                .digest(facts.getBytes(java.nio.charset.StandardCharsets.UTF_8))); }
        catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    public static TravelClaimRoadLegCalculation calculate(TravelClaimJourneyLeg leg, TadaRoadResolution rate, boolean billProvided) {
        if (leg.getDistanceKm() == null || leg.getDistanceKm().signum() <= 0 || rate.ratePerKm() == null || rate.ratePerKm().signum() <= 0) {
            return new TravelClaimRoadLegCalculation(leg.getId(), leg.getSequenceNo(), leg.getRoadVehicleType(), "UNRESOLVED",
                    "Positive distance and a configured positive mileage rate are required", rate.roadRowId(), rate.fareBasis(), null);
        }
        BigDecimal ceiling = leg.getDistanceKm().multiply(rate.ratePerKm()).setScale(2, RoundingMode.HALF_UP);
        if (rate.maxAmount() != null) ceiling = ceiling.min(rate.maxAmount());
        boolean owned = leg.isSelfVehicleMileageClaim() || "OWN_CAR".equals(leg.getRoadVehicleType());
        BigDecimal actual = leg.getFareAmount();
        if (!owned && ((billProvided && actual == null) || (actual != null && actual.signum() < 0))) {
            return new TravelClaimRoadLegCalculation(leg.getId(), leg.getSequenceNo(), leg.getRoadVehicleType(), "UNRESOLVED",
                    "Enter the non-negative fare amount shown on the linked road bill before calculation", rate.roadRowId(),
                    "ACTUAL_UP_TO_RATE_CEILING", null, ceiling, leg.isActualFareClaim(), actual, billProvided);
        }
        BigDecimal eligible = !owned && actual != null ? actual.min(ceiling) : ceiling;
        String reason = "Rate ceiling: " + leg.getDistanceKm() + " km x " + rate.ratePerKm() + "/km";
        if (!owned && actual != null) reason += ". Recorded fare is limited to the configured ceiling; lower actual fare applies automatically";
        else reason += owned ? ". Own vehicle mileage settlement" : ". No recorded fare or bill; configured mileage settlement";
        if (!owned && leg.isActualFareClaim()) reason += billProvided
                ? ". Above-ceiling actual fare requires explicitly approved Finance authorization"
                : ". Actual fare request requires a linked road bill before submission";
        return new TravelClaimRoadLegCalculation(leg.getId(), leg.getSequenceNo(), leg.getRoadVehicleType(), "RESOLVED", reason,
                rate.roadRowId(), !owned && actual != null ? "ACTUAL_UP_TO_RATE_CEILING" : "RATE_CEILING",
                eligible, ceiling, leg.isActualFareClaim(), actual, billProvided);
    }

    public static BigDecimal authorizedNet(BigDecimal baseNet, List<ActualOption> options, List<Long> selected) {
        if (baseNet == null) throw new BusinessRuleViolationException("A complete calculation is required before Finance approval");
        List<Long> ids = selected == null ? List.of() : selected;
        if (ids.stream().anyMatch(Objects::isNull) || new HashSet<>(ids).size() != ids.size()) throw new BusinessRuleViolationException("Actual road approval selections must be unique leg IDs");
        BigDecimal total = baseNet;
        for (Long id : ids) {
            ActualOption option = options.stream().filter(o -> id.equals(o.legId())).findFirst()
                    .orElseThrow(() -> new BusinessRuleViolationException("Selected actual-fare leg does not belong to this claim"));
            if (!option.requested() || !option.billProvided() || option.claimedAmount() == null || option.claimedAmount().signum() <= 0 || option.ceilingAmount() == null || option.baselineAmount() == null) {
                throw new BusinessRuleViolationException("Actual road fare approval requires an employee request, supporting bill and resolved ceiling");
            }
            total = total.add(option.claimedAmount().subtract(option.baselineAmount()));
        }
        return total.max(BigDecimal.ZERO);
    }
}
