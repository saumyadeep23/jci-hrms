package in.gov.jci.hrms.dto;

import java.util.List;

/**
 * Employee-facing TA/DA entitlement - never the raw tada_rate_master table (blank/unused and not
 * an authoritative policy source) or any master table directly. Shows only what applies to the
 * resolved employee's own Pay Scale/posting-office context, as of today, resolved exclusively
 * from the five authoritative policy tables: tada_journey_entitlement, tada_road_entitlement,
 * tada_local_tour_entitlement, tada_outstation_entitlement, tada_da_duration_slab.
 *
 * <p>{@code designationId}/{@code designationTitle} are profile display only - never a policy
 * key. {@code gradeScaleId}/{@code scaleCode} (Pay Scale) and {@code regionalOfficeCityClass}
 * are the actual resolution keys. Each category list may be empty - the notes list explains why
 * (per-category, not a single catch-all message) rather than silently showing nothing.
 */
public record EmployeeTadaEntitlementResponse(
        Long employeeId,
        Long designationId,
        String designationTitle,
        Long gradeScaleId,
        String scaleCode,
        String regionalOfficeCityClass,
        TadaPolicySummaryResponse policy,
        List<TadaJourneyEntitlementResponse> journeyEntitlements,
        List<TadaPolicyRuleCatalogResponse.RoadRule> roadEntitlements,
        List<TadaPolicyRuleCatalogResponse.LocalTourRule> localTourEntitlements,
        List<TadaPolicyRuleCatalogResponse.OutstationRule> outstationEntitlements,
        List<TadaPolicyRuleCatalogResponse.DurationRule> durationRules,
        List<String> notes
) {
}
