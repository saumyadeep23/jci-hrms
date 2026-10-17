package in.gov.jci.hrms.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * Release 14 unified establishment analytics snapshot. All counts are stock or workflow state
 * as of businessDate (IST); stock counts come from WorkforcePlanningService and are authoritative.
 * Workflow counts are separate tallies and must not be summed with stock without explicit business intent.
 */
public record EstablishmentAnalyticsResponse(
        LocalDate businessDate,
        Instant calculatedAt,
        StockSummary stock,
        List<WorkforcePlanningResponse.Group> groups,
        RecruitmentSummary recruitment,
        PromotionSummary promotions,
        SeparationSummary separations,
        WorkforceForecastResponse forecast,
        List<AnalyticsDiagnostic> diagnostics,
        Map<String, String> metaDefinitions
) {

    public record StockSummary(
            int sanctioned, long allocated, long occupied, long vacant,
            long reserved, long unavailable, long unallocated, long excessSeats, long excessIncumbents
    ) {}

    public record RecruitmentSummary(
            long openRequisitions, long awaitingAppointment, long appointedPendingJoining, long joined
    ) {}

    public record PromotionSummary(
            long pendingApproval, long approvedPendingExecution, long executed, long failed, long expired
    ) {}

    public record SeparationSummary(
            long pendingApproval, long approved, long effective
    ) {}

    public record AnalyticsDiagnostic(String code, Long postId, String detail) {}
}
