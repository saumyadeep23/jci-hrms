package in.gov.jci.hrms.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * Employee portal: create/update draft LTC application.
 * All fields are validated at submit time; DRAFT creation accepts partial input.
 * journeyMode and travelCategory are optional for DRAFT but validated at submit.
 */
public record LtcApplicationRequest(
        Long entitlementId,
        String journeyFrom,
        String journeyTo,
        LocalDate journeyStartDate,
        LocalDate journeyEndDate,
        String journeyMode,
        String travelCategory,
        LocalDate journeyBusinessDate,
        Long almsLeaveApplicationId,
        List<Long> selectedTravellerIds,
        Boolean includeSelf,
        String remarks,
        Boolean advanceRequested,
        String placeToBeVisited
) {
    /** Keeps existing service and integration callers source-compatible; legacy applications include the employee. */
    public LtcApplicationRequest(Long entitlementId, String journeyFrom, String journeyTo,
                                 LocalDate journeyStartDate, LocalDate journeyEndDate,
                                 String journeyMode, String travelCategory, LocalDate journeyBusinessDate,
                                 Long almsLeaveApplicationId, List<Long> selectedTravellerIds,
                                 String remarks, Boolean advanceRequested, String placeToBeVisited) {
        this(entitlementId, journeyFrom, journeyTo, journeyStartDate, journeyEndDate,
                journeyMode, travelCategory, journeyBusinessDate, almsLeaveApplicationId,
                selectedTravellerIds, true, remarks, advanceRequested, placeToBeVisited);
    }
}
