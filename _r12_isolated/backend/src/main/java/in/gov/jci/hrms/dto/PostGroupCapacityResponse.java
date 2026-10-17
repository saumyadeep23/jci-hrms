package in.gov.jci.hrms.dto;

import java.time.LocalDate;

public record PostGroupCapacityResponse(
        Long groupId,
        String groupCode,
        String title,
        String cadre,
        LocalDate asOf,
        int sanctionedCount,
        long seatsActive,
        long seatsOccupied,
        long seatsVacant,
        long seatsUnmapped,
        long capacityRemaining,
        boolean capacityBreach
) {}
