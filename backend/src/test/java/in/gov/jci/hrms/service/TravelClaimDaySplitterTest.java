package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.CityCategory;
import in.gov.jci.hrms.entity.HraCategory;
import in.gov.jci.hrms.entity.TravelClaim;
import in.gov.jci.hrms.entity.TravelClaimJourneyLeg;
import in.gov.jci.hrms.entity.TravelClaimOvernightStay;
import in.gov.jci.hrms.entity.TravelClaimTourLocation;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TravelClaimDaySplitterTest {

    /** TravelClaimDaySplitter.split reads tourNature from the claim (claim-level, since V214) - never
     * from the leg. Every test builds its own claim with the tourNature it needs. */
    private static TravelClaim claim(String tourNature) {
        TravelClaim claim = new TravelClaim();
        claim.setTourNature(tourNature);
        return claim;
    }

    private static TravelClaimJourneyLeg leg(int seq, LocalDate depDate, LocalTime depTime,
                                               LocalDate arrDate, LocalTime arrTime) {
        TravelClaimJourneyLeg leg = new TravelClaimJourneyLeg();
        leg.setSequenceNo(seq);
        leg.setDepartureStation("A");
        leg.setDepartureDate(depDate);
        leg.setDepartureTime(depTime);
        leg.setArrivalStation("B");
        leg.setArrivalDate(arrDate);
        leg.setArrivalTime(arrTime);
        leg.setJourneyMode("AIR");
        return leg;
    }

    private static TravelClaimOvernightStay stay(int seq, LocalDate stayDate, int nights,
                                                   LocalDateTime checkIn, LocalDateTime checkOut, String tadaCityClass) {
        TravelClaimOvernightStay stay = new TravelClaimOvernightStay();
        stay.setSequenceNo(seq);
        stay.setStayDate(stayDate);
        stay.setCityOrLocation("City");
        stay.setCheckInDateTime(checkIn);
        stay.setCheckOutDateTime(checkOut);
        stay.setNumberOfNights(nights);
        stay.setAccommodationType("HOTEL");
        if (tadaCityClass != null) {
            stay.setTourLocation(tourLocation(tadaCityClass));
        }
        return stay;
    }

    /** Builds a canonical Tour Location resolving to the given tadaCityClass ("X_CITY" or "OTHERS"). */
    private static TravelClaimTourLocation tourLocation(String tadaCityClass) {
        HraCategory hra = new HraCategory();
        ReflectionTestUtils.setField(hra, "categoryCode", "X_CITY".equals(tadaCityClass) ? "X" : "Y");
        CityCategory city = new CityCategory();
        ReflectionTestUtils.setField(city, "hraCategory", hra);
        TravelClaimTourLocation location = new TravelClaimTourLocation();
        location.setCity(city);
        return location;
    }

    private static TravelClaimTourLocation tourLocation(String tadaCityClass, String cityName, String stateCode) {
        TravelClaimTourLocation location = tourLocation(tadaCityClass);
        ReflectionTestUtils.setField(location.getCity(), "cityName", cityName);
        ReflectionTestUtils.setField(location.getCity(), "stateCode", stateCode);
        return location;
    }

    // ---- Worked DA examples -----------------------------------------------------

    @Test
    void departureAt9_30pm_countsOnlyTwoHoursThirtyMinutesThatDay() {
        TravelClaimJourneyLeg leg = leg(1, LocalDate.of(2026, 3, 1), LocalTime.of(21, 30),
                LocalDate.of(2026, 3, 2), LocalTime.of(6, 0));

        var result = (TravelClaimDaySplitter.DaySplitResult.Success)
                TravelClaimDaySplitter.split(claim("OUTSTATION"), List.of(leg), List.of());

        assertThat(result.days()).hasSize(2);
        assertThat(result.days().get(0).date()).isEqualTo(LocalDate.of(2026, 3, 1));
        assertThat(result.days().get(0).minutesAway()).isEqualTo(150); // 21:30 -> 24:00
    }

    @Test
    void finalDayEndingAt5am_countsFiveHoursThatDay() {
        TravelClaimJourneyLeg leg = leg(1, LocalDate.of(2026, 3, 1), LocalTime.of(21, 30),
                LocalDate.of(2026, 3, 2), LocalTime.of(5, 0));

        var result = (TravelClaimDaySplitter.DaySplitResult.Success)
                TravelClaimDaySplitter.split(claim("OUTSTATION"), List.of(leg), List.of());

        assertThat(result.days().get(1).date()).isEqualTo(LocalDate.of(2026, 3, 2));
        assertThat(result.days().get(1).minutesAway()).isEqualTo(300); // 00:00 -> 05:00
    }

    @Test
    void finalDayEndingAt9am_countsNineHoursThatDay() {
        TravelClaimJourneyLeg leg = leg(1, LocalDate.of(2026, 3, 1), LocalTime.of(21, 30),
                LocalDate.of(2026, 3, 2), LocalTime.of(9, 0));

        var result = (TravelClaimDaySplitter.DaySplitResult.Success)
                TravelClaimDaySplitter.split(claim("OUTSTATION"), List.of(leg), List.of());

        assertThat(result.days().get(1).minutesAway()).isEqualTo(540); // 00:00 -> 09:00
    }

    // ---- Gap days are NOT disconnection -------------------------------------------

    @Test
    void gapDayWithNoLegOrStay_stillCountsAsFullAwayDay_andInheritsTourNature() {
        TravelClaimJourneyLeg outbound = leg(1, LocalDate.of(2026, 3, 1), LocalTime.of(9, 0),
                LocalDate.of(2026, 3, 1), LocalTime.of(12, 0));
        outbound.setTourLocation(tourLocation("X_CITY"));
        TravelClaimJourneyLeg returnLeg = leg(2, LocalDate.of(2026, 3, 5), LocalTime.of(9, 0),
                LocalDate.of(2026, 3, 5), LocalTime.of(18, 0));
        returnLeg.setTourLocation(tourLocation("X_CITY"));

        var result = (TravelClaimDaySplitter.DaySplitResult.Success)
                TravelClaimDaySplitter.split(claim("OUTSTATION"), List.of(outbound, returnLeg), List.of());

        // 5 calendar days: Mar 1 (partial), Mar 2-4 (gap, full day), Mar 5 (partial)
        assertThat(result.days()).hasSize(5);
        TravelClaimDaySplitter.DayResult gapDay = result.days().get(2); // Mar 3
        assertThat(gapDay.date()).isEqualTo(LocalDate.of(2026, 3, 3));
        assertThat(gapDay.minutesAway()).isEqualTo(1440);
        assertThat(gapDay.tourNature()).isEqualTo("OUTSTATION");
        assertThat(gapDay.cityCategory()).isEqualTo("X_CITY");
        assertThat(gapDay.incompleteInput()).isFalse();
    }

    // ---- Missing boundary time: never default to midnight -------------------------

    @Test
    void firstLegMissingDepartureTime_returnsMissingBoundaryTime() {
        TravelClaimJourneyLeg leg = leg(1, LocalDate.of(2026, 3, 1), null,
                LocalDate.of(2026, 3, 1), LocalTime.of(18, 0));

        var result = TravelClaimDaySplitter.split(claim("OUTSTATION"), List.of(leg), List.of());

        assertThat(result).isInstanceOf(TravelClaimDaySplitter.DaySplitResult.MissingBoundaryTime.class);
    }

    @Test
    void lastLegMissingArrivalTime_andNoStayToGovernEnd_returnsMissingBoundaryTime() {
        TravelClaimJourneyLeg leg = leg(1, LocalDate.of(2026, 3, 1), LocalTime.of(9, 0),
                LocalDate.of(2026, 3, 1), null);

        var result = TravelClaimDaySplitter.split(claim("OUTSTATION"), List.of(leg), List.of());

        assertThat(result).isInstanceOf(TravelClaimDaySplitter.DaySplitResult.MissingBoundaryTime.class);
    }

    @Test
    void lastLegMissingArrivalTime_butStayCheckoutOnStrictlyLaterDay_usesStayCheckoutAsEnd() {
        TravelClaimJourneyLeg leg = leg(1, LocalDate.of(2026, 3, 1), LocalTime.of(9, 0),
                LocalDate.of(2026, 3, 1), null);
        TravelClaimOvernightStay stay = stay(1, LocalDate.of(2026, 3, 1), 1,
                LocalDate.of(2026, 3, 1).atTime(20, 0), LocalDate.of(2026, 3, 2).atTime(9, 0), "OTHERS");

        var result = (TravelClaimDaySplitter.DaySplitResult.Success)
                TravelClaimDaySplitter.split(claim("OUTSTATION"), List.of(leg), List.of(stay));

        assertThat(result.days()).hasSize(2);
        assertThat(result.days().get(1).date()).isEqualTo(LocalDate.of(2026, 3, 2));
        assertThat(result.days().get(1).minutesAway()).isEqualTo(540); // 00:00 -> 09:00
    }

    // ---- Conflicting stay city categories -----------------------------------------

    @Test
    void conflictingStayCityCategoriesOnSameDay_marksIncompleteInput() {
        TravelClaimJourneyLeg leg = leg(1, LocalDate.of(2026, 3, 1), LocalTime.of(9, 0),
                LocalDate.of(2026, 3, 1), LocalTime.of(18, 0));
        TravelClaimOvernightStay stayA = stay(1, LocalDate.of(2026, 3, 1), 1,
                LocalDate.of(2026, 3, 1).atTime(20, 0), LocalDate.of(2026, 3, 2).atTime(9, 0), "X_CITY");
        TravelClaimOvernightStay stayB = stay(2, LocalDate.of(2026, 3, 1), 1,
                LocalDate.of(2026, 3, 1).atTime(21, 0), LocalDate.of(2026, 3, 2).atTime(8, 0), "OTHERS");

        var result = (TravelClaimDaySplitter.DaySplitResult.Success)
                TravelClaimDaySplitter.split(claim("OUTSTATION"), List.of(leg), List.of(stayA, stayB));

        TravelClaimDaySplitter.DayResult day1 = result.days().get(0);
        assertThat(day1.incompleteInput()).isTrue();
        assertThat(day1.incompleteReason()).contains("Conflicting city categories");
        assertThat(day1.cityCategory()).isNull();
    }

    // ---- Missing linked Tour Location on an outstation day: fail-closed -----------

    @Test
    void outstationDay_withNoLinkedTourLocationAnywhere_marksIncompleteInput() {
        TravelClaimJourneyLeg leg = leg(1, LocalDate.of(2026, 3, 1), LocalTime.of(9, 0),
                LocalDate.of(2026, 3, 1), LocalTime.of(18, 0));
        // No tourLocation set on the leg, and no overnight stay at all.

        var result = (TravelClaimDaySplitter.DaySplitResult.Success)
                TravelClaimDaySplitter.split(claim("OUTSTATION"), List.of(leg), List.of());

        TravelClaimDaySplitter.DayResult day = result.days().get(0);
        assertThat(day.cityCategory()).isNull();
        assertThat(day.incompleteInput()).isTrue();
        assertThat(day.incompleteReason()).contains("No city category could be determined");
    }

    // ---- Multi-city tours: each day resolves its own linked location ---------------

    @Test
    void multiCityTour_delhiThenJaipur_eachDayResolvesItsOwnLinkedLocation() {
        // Mar 1-2: Delhi (X category -> X_CITY). Mar 3-4: Jaipur (Y category -> OTHERS).
        TravelClaimJourneyLeg toDelhi = leg(1, LocalDate.of(2026, 3, 1), LocalTime.of(9, 0),
                LocalDate.of(2026, 3, 1), LocalTime.of(12, 0));
        toDelhi.setTourLocation(tourLocation("X_CITY", "Delhi", "DL"));
        TravelClaimOvernightStay delhiStay = stay(1, LocalDate.of(2026, 3, 1), 1,
                LocalDate.of(2026, 3, 1).atTime(20, 0), LocalDate.of(2026, 3, 2).atTime(9, 0), null);
        delhiStay.setTourLocation(tourLocation("X_CITY", "Delhi", "DL"));

        TravelClaimJourneyLeg toJaipur = leg(2, LocalDate.of(2026, 3, 3), LocalTime.of(9, 0),
                LocalDate.of(2026, 3, 3), LocalTime.of(12, 0));
        toJaipur.setTourLocation(tourLocation("OTHERS", "Jaipur", "RJ"));
        TravelClaimOvernightStay jaipurStay = stay(2, LocalDate.of(2026, 3, 3), 1,
                LocalDate.of(2026, 3, 3).atTime(20, 0), LocalDate.of(2026, 3, 4).atTime(9, 0), null);
        jaipurStay.setTourLocation(tourLocation("OTHERS", "Jaipur", "RJ"));

        var result = (TravelClaimDaySplitter.DaySplitResult.Success) TravelClaimDaySplitter.split(
                claim("OUTSTATION"), List.of(toDelhi, toJaipur), List.of(delhiStay, jaipurStay));

        assertThat(result.days()).extracting(TravelClaimDaySplitter.DayResult::date, TravelClaimDaySplitter.DayResult::cityCategory)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(LocalDate.of(2026, 3, 1), "X_CITY"),
                        org.assertj.core.groups.Tuple.tuple(LocalDate.of(2026, 3, 2), "X_CITY"),
                        org.assertj.core.groups.Tuple.tuple(LocalDate.of(2026, 3, 3), "OTHERS"),
                        org.assertj.core.groups.Tuple.tuple(LocalDate.of(2026, 3, 4), "OTHERS"));
        assertThat(result.days()).noneMatch(TravelClaimDaySplitter.DayResult::incompleteInput);
    }

    // ---- Local tour days never need a city category --------------------------------

    @Test
    void localTourDay_hasNullCityCategory_andIsNotIncomplete() {
        TravelClaimJourneyLeg leg = leg(1, LocalDate.of(2026, 3, 1), LocalTime.of(9, 0),
                LocalDate.of(2026, 3, 1), LocalTime.of(18, 0));

        var result = (TravelClaimDaySplitter.DaySplitResult.Success)
                TravelClaimDaySplitter.split(claim("LOCAL_TOUR"), List.of(leg), List.of());

        TravelClaimDaySplitter.DayResult day = result.days().get(0);
        assertThat(day.cityCategory()).isNull();
        assertThat(day.incompleteInput()).isFalse();
    }

    @Test
    void noLegs_returnsEmptySuccess() {
        var result = (TravelClaimDaySplitter.DaySplitResult.Success)
                TravelClaimDaySplitter.split(claim("OUTSTATION"), List.of(), List.of());
        assertThat(result.days()).isEmpty();
    }
    @Test
    void otherDestinationOnLegAndOvernightStayUsesNonXWithoutCityMaster() {
        var destination = new TravelClaimTourLocation();
        destination.setOtherDestination("Siliguri", "WB");
        var journey = leg(1, LocalDate.of(2026, 3, 1), LocalTime.of(9, 0),
                LocalDate.of(2026, 3, 1), LocalTime.of(13, 0));
        journey.setTourLocation(destination);
        var overnight = stay(1, LocalDate.of(2026, 3, 1), 1,
                LocalDateTime.of(2026, 3, 1, 14, 0), LocalDateTime.of(2026, 3, 2, 9, 0), null);
        overnight.setTourLocation(destination);
        var result = (TravelClaimDaySplitter.DaySplitResult.Success)
                TravelClaimDaySplitter.split(claim("OUTSTATION"), List.of(journey), List.of(overnight));
        assertThat(result.days()).isNotEmpty().allSatisfy(day -> {
            assertThat(day.cityCategory()).isEqualTo("OTHERS");
            assertThat(day.incompleteInput()).isFalse();
        });
    }

}
