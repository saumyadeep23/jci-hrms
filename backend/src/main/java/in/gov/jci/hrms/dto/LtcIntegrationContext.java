package in.gov.jci.hrms.dto;

import java.util.List;

/**
 * Master LTC-4 integration facade DTO.
 *
 * <p>Stable snapshot-ready aggregate of authoritative data from PIMS Core,
 * ALMS and JCI TA/DA consumed by the LTC sanction workflow (LTC-5).
 *
 * <p>leaveValidation is null when no leave application ID is supplied.
 */
public record LtcIntegrationContext(
        LtcEmployeeContext employee,
        LtcHomeTownContext homeTown,
        List<LtcTravellerCandidate> approvedTravellers,
        LtcLeaveValidation leaveValidation,  // null if no leave referenced
        LtcTadaEntitlement tadaEntitlement,
        boolean allMandatoryDataPresent,     // false when any mandatory source is absent/inconsistent
        List<String> missingDataReasons      // populated when !allMandatoryDataPresent
) {}
