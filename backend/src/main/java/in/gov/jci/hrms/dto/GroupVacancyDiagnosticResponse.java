package in.gov.jci.hrms.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * Read-only vacancy diagnostic for a sanctioned scale group.
 * Never creates a promotion or reserves a vacancy.
 */
public record GroupVacancyDiagnosticResponse(
        Long groupId,
        String groupCode,
        String groupTitle,
        String cadre,
        LocalDate asOf,
        int sanctionedCount,
        long activePostCount,
        long occupiedCount,
        long vacantCount,
        List<ScaleVacancyEntry> byScale
) {
    public record ScaleVacancyEntry(
            Long scaleId,
            String scaleCode,
            int hierarchyLevel,
            long activePostCount,
            long occupiedCount,
            long vacantCount
    ) {}
}
