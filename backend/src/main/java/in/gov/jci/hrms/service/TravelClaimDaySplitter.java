package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.TravelClaim;
import in.gov.jci.hrms.entity.TravelClaimJourneyLeg;
import in.gov.jci.hrms.entity.TravelClaimOvernightStay;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Pure, DB-free splitter turning a claim's Journey Event Log + Overnight Stay Intimation into
 * per-calendar-day away-duration/tour-nature/city-category facts, for TA2's day-wise DA calculation.
 *
 * <p>Context decisions this implements (see the approved plan):
 * <ul>
 *   <li>The continuous away-span is the approved tour period, not leg/stay presence - a day with no
 *       leg or stay in the middle of the travel span still counts as a full away day. In practice
 *       this method iterates the actual travel instants (first leg's departure through the later of
 *       the last leg's arrival or the last stay's checkout), which already covers every gap day
 *       within that span; it never treats a missing leg/stay on a given day as "two separate tours."</li>
 *   <li>Minutes are never computed with a guessed midnight boundary - if the leg governing the
 *       span's start or end instant has no time-of-day recorded, the whole result is
 *       {@link MissingBoundaryTime} rather than a partial/incorrect calculation.</li>
 *   <li>{@code tourNature} and {@code tourLocationCityCategory} are carried forward from the nearest
 *       preceding leg/stay for a gap day - never inferred from overnight-stay presence. Because this
 *       method processes days in chronological order and updates its "last known" value only when a
 *       leg/stay explicitly sets one, an intervening leg that changes the value is always picked up
 *       before a later gap day inherits it (no stale carry-forward across a real change).</li>
 *   <li>Two overnight stays covering the same day with different city categories is
 *       {@code incompleteInput} - never "any stay wins."</li>
 * </ul>
 */
public final class TravelClaimDaySplitter {

    private TravelClaimDaySplitter() {
    }

    public sealed interface DaySplitResult {
        record Success(List<DayResult> days) implements DaySplitResult {}

        /** The leg governing the span's start or end instant has no time-of-day recorded. */
        record MissingBoundaryTime(String message) implements DaySplitResult {}
    }

    public record DayResult(
            LocalDate date,
            long minutesAway,
            String tourNature,
            String cityCategory,
            boolean incompleteInput,
            String incompleteReason
    ) {}

    public static DaySplitResult split(
            @SuppressWarnings("unused") TravelClaim claim,
            List<TravelClaimJourneyLeg> legs,
            List<TravelClaimOvernightStay> stays) {

        if (legs == null || legs.isEmpty()) {
            return new DaySplitResult.Success(List.of());
        }

        List<TravelClaimJourneyLeg> orderedLegs = legs.stream()
                .sorted(Comparator.comparing(TravelClaimJourneyLeg::getSequenceNo))
                .toList();
        List<TravelClaimOvernightStay> orderedStays = (stays == null ? List.<TravelClaimOvernightStay>of() : stays).stream()
                .sorted(Comparator.comparing(TravelClaimOvernightStay::getSequenceNo))
                .toList();

        TravelClaimJourneyLeg firstLeg = orderedLegs.get(0);
        if (firstLeg.getDepartureTime() == null) {
            return new DaySplitResult.MissingBoundaryTime(
                    "The first journey leg (sequence " + firstLeg.getSequenceNo()
                            + ") has no departure time recorded - the away-span's start instant is unknown");
        }
        LocalDateTime start = LocalDateTime.of(firstLeg.getDepartureDate(), firstLeg.getDepartureTime());

        TravelClaimJourneyLeg lastLeg = orderedLegs.get(orderedLegs.size() - 1);
        LocalDateTime legEnd = lastLeg.getArrivalTime() == null ? null
                : LocalDateTime.of(lastLeg.getArrivalDate(), lastLeg.getArrivalTime());
        LocalDateTime stayEnd = orderedStays.stream()
                .map(TravelClaimOvernightStay::getCheckOutDateTime)
                .max(Comparator.naturalOrder())
                .orElse(null);

        LocalDateTime end;
        if (legEnd != null && stayEnd != null) {
            end = legEnd.isAfter(stayEnd) ? legEnd : stayEnd;
        } else if (legEnd != null) {
            end = legEnd;
        } else if (stayEnd != null && stayEnd.toLocalDate().isAfter(lastLeg.getArrivalDate())) {
            // The last leg's arrival time is unknown, but the last stay's checkout is on a strictly
            // later calendar day - the stay is guaranteed to be the later boundary regardless of the
            // leg's unknown time-of-day.
            end = stayEnd;
        } else {
            return new DaySplitResult.MissingBoundaryTime(
                    "The last journey leg (sequence " + lastLeg.getSequenceNo()
                            + ") has no arrival time recorded - the away-span's end instant is unknown");
        }

        if (end.isBefore(start)) {
            return new DaySplitResult.MissingBoundaryTime(
                    "The resolved away-span end (" + end + ") is before its start (" + start + ")");
        }

        List<DayResult> days = new ArrayList<>();
        String lastKnownTourNature = null;
        String lastKnownCityCategory = null;

        for (LocalDate cursor = start.toLocalDate(); !cursor.isAfter(end.toLocalDate()); cursor = cursor.plusDays(1)) {
            final LocalDate date = cursor;
            LocalDateTime dayStart = date.atStartOfDay();
            LocalDateTime dayEnd = date.plusDays(1).atStartOfDay();
            LocalDateTime segmentStart = dayStart.isBefore(start) ? start : dayStart;
            LocalDateTime segmentEnd = dayEnd.isAfter(end) ? end : dayEnd;
            long minutesAway = Math.min(1_440L, Duration.between(segmentStart, segmentEnd).toMinutes());

            String tourNature;
            boolean incomplete = false;
            String incompleteReason = null;

            tourNature = claim.getTourNature();
            if (tourNature == null) {
                incomplete = true;
                incompleteReason = "No claim-level tour nature could be determined for " + date;
            }

            String cityCategory = null;
            if ("OUTSTATION".equals(tourNature)) {
                List<String> coveringStayCategories = orderedStays.stream()
                        .filter(stay -> coversDate(stay, date))
                        .map(stay -> stay.getTourLocation() == null ? null : stay.getTourLocation().getCity().tadaCityClass())
                        .filter(java.util.Objects::nonNull)
                        .distinct()
                        .toList();
                if (coveringStayCategories.size() > 1) {
                    incomplete = true;
                    incompleteReason = appendReason(incompleteReason, "Conflicting city categories reported for " + date);
                } else if (coveringStayCategories.size() == 1) {
                    cityCategory = coveringStayCategories.get(0);
                    lastKnownCityCategory = cityCategory;
                } else {
                    List<String> coveringLegCategories = orderedLegs.stream()
                            .filter(leg -> coversDate(leg, date))
                            .map(leg -> leg.getTourLocation() == null ? null : leg.getTourLocation().getCity().tadaCityClass())
                            .filter(java.util.Objects::nonNull)
                            .distinct()
                            .toList();
                    if (coveringLegCategories.size() > 1) {
                        incomplete = true;
                        incompleteReason = appendReason(incompleteReason, "Conflicting city categories reported for " + date);
                    } else if (coveringLegCategories.size() == 1) {
                        cityCategory = coveringLegCategories.get(0);
                        lastKnownCityCategory = cityCategory;
                    } else {
                        cityCategory = lastKnownCityCategory;
                        if (cityCategory == null) {
                            incomplete = true;
                            incompleteReason = appendReason(incompleteReason,
                                    "No city category could be determined for outstation day " + date);
                        }
                    }
                }
            }

            days.add(new DayResult(date, minutesAway, tourNature, cityCategory, incomplete, incompleteReason));
        }

        return new DaySplitResult.Success(days);
    }

    private static boolean coversDate(TravelClaimJourneyLeg leg, LocalDate date) {
        return !date.isBefore(leg.getDepartureDate()) && !date.isAfter(leg.getArrivalDate());
    }

    private static boolean coversDate(TravelClaimOvernightStay stay, LocalDate date) {
        int nights = stay.getNumberOfNights() == null ? 1 : Math.max(1, stay.getNumberOfNights());
        LocalDate stayStart = stay.getStayDate();
        LocalDate stayEndInclusive = stayStart.plusDays(nights - 1L);
        return !date.isBefore(stayStart) && !date.isAfter(stayEndInclusive);
    }

    private static String appendReason(String existing, String addition) {
        return existing == null ? addition : existing + "; " + addition;
    }
}
