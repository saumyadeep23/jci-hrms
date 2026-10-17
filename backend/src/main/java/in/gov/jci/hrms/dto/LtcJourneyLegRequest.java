package in.gov.jci.hrms.dto;

import java.time.LocalDate;

/**
 * Employee portal: add or update one journey leg. sequenceNo is optional on add
 * (appended at the end when omitted); required on update only to reorder explicitly
 * via the dedicated reorder endpoint.
 */
public record LtcJourneyLegRequest(
        String fromPlace,
        String toPlace,
        LocalDate journeyDate,
        String journeyMode,
        String travelCategory
) {}
