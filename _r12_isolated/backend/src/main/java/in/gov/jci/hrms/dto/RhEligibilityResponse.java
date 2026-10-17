package in.gov.jci.hrms.dto;

import java.time.LocalDate;

public record RhEligibilityResponse(
        Long holidayId,
        LocalDate holidayDate,
        String holidayName,
        boolean eligible,
        String reason,
        LocalDate retrospectiveDeadline
) { }
