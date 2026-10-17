package in.gov.jci.hrms.dto;

import java.util.List;

public record EstablishmentSummaryResponse(
        long totalSanctioned,
        long totalOccupied,
        long totalAssignableVacant,
        long totalFrozen,
        long totalAbolished,
        List<CategoryBreakdown> byCategory
) {
    public record CategoryBreakdown(
            String rosterCategory,
            long sanctioned,
            long occupied,
            long assignableVacant,
            long frozen,
            long abolished
    ) {
    }
}
