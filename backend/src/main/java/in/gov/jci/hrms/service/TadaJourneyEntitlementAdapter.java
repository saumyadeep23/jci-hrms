package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.LtcTadaEntitlement;
import in.gov.jci.hrms.dto.TadaJourneyResolution;
import in.gov.jci.hrms.entity.GradeScaleMaster;
import in.gov.jci.hrms.entity.TadaJourneyEntitlement;
import in.gov.jci.hrms.entity.TadaPolicy;
import in.gov.jci.hrms.repository.TadaJourneyEntitlementRepository;
import in.gov.jci.hrms.repository.TadaPolicyRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * Authoritative TA/DA journey entitlement resolver for LTC.
 *
 * <p>Resolution contract (fail-closed throughout):
 * <ol>
 *   <li>No active LTC TA/DA policy effective as of the business date → NOT_CONFIGURED.</li>
 *   <li>Multiple effective LTC policies → UNRESOLVED; no implicit precedence.</li>
 *   <li>journeyMode or travelCategory is null → UNRESOLVED.</li>
 *   <li>Grade scale not provided → UNRESOLVED.</li>
 *   <li>No row (active + applicable_for_ltc) for (policy, grade, mode, category) → UNRESOLVED.</li>
 *   <li>Row found but admissible=false → NON_ADMISSIBLE (configured but non-admissible).</li>
 *   <li>All checks pass → RESOLVED with full immutable evidence.</li>
 * </ol>
 *
 * <p>This service is read-only; it never creates, modifies or deletes TA/DA records.
 */
@Service
@Transactional(readOnly = true)
public class TadaJourneyEntitlementAdapter {

    private final TadaPolicyRepository policyRepository;
    private final TadaJourneyEntitlementRepository entitlementRepository;

    public TadaJourneyEntitlementAdapter(
            TadaPolicyRepository policyRepository,
            TadaJourneyEntitlementRepository entitlementRepository) {
        this.policyRepository = policyRepository;
        this.entitlementRepository = entitlementRepository;
    }

    /**
     * Resolves the journey entitlement for a given grade scale, mode, category and business date.
     *
     * @param gradeScale      the employee's authoritative grade scale as of the business date
     * @param journeyMode     selected journey mode (AIR/RAIL/WATER)
     * @param travelCategory  CONVENTIONAL/CHAIR_CAR for RAIL; STANDARD for AIR/WATER
     * @param businessDate    the journey business date for policy effective-date evaluation
     */
    public LtcTadaEntitlement resolve(
            GradeScaleMaster gradeScale,
            String journeyMode,
            String travelCategory,
            LocalDate businessDate) {

        if (gradeScale == null) {
            return LtcTadaEntitlement.unresolved("No grade scale assigned to employee for the requested business date");
        }
        if (journeyMode == null || journeyMode.isBlank()) {
            return LtcTadaEntitlement.unresolved("Journey mode is required for entitlement resolution");
        }
        if (travelCategory == null || travelCategory.isBlank()) {
            return LtcTadaEntitlement.unresolved("Travel category is required for entitlement resolution");
        }
        if (businessDate == null) {
            return LtcTadaEntitlement.unresolved("Business date is required for entitlement resolution");
        }

        List<TadaPolicy> policies = policyRepository.findActiveLtcPoliciesAsOf(businessDate);
        if (policies.isEmpty()) {
            return LtcTadaEntitlement.notConfigured();
        }

        if (policies.size() != 1) return LtcTadaEntitlement.unresolved("Ambiguous effective LTC TA/DA policy");
        TadaPolicy policy = policies.get(0);

        Optional<TadaJourneyEntitlement> rowOpt = entitlementRepository
                .findByPolicy_IdAndGradeScale_IdAndJourneyModeAndTravelCategoryAndActiveAndApplicableForLtc(
                        policy.getId(), gradeScale.getId(),
                        journeyMode, TravelClassMasterService.entitlementCategory(journeyMode, travelCategory), true, true);

        if (rowOpt.isEmpty()) {
            return LtcTadaEntitlement.unresolved(
                    "No TA/DA journey entitlement configured for grade " + gradeScale.getScaleCode()
                    + ", mode " + journeyMode + ", category " + travelCategory
                    + " under policy " + policy.getPolicyCode());
        }

        TadaJourneyEntitlement row = rowOpt.get();
        if (!row.isAdmissible()) {
            return LtcTadaEntitlement.nonAdmissible(
                    policy.getId(), policy.getPolicyCode(), policy.getVersion(),
                    policy.getEffectiveFrom(), policy.getEffectiveTo(),
                    row.getId(), gradeScale.getId(), gradeScale.getScaleCode(),
                    journeyMode, travelCategory,
                    row.getClassCode(), row.getClassLabel(), businessDate);
        }

        return LtcTadaEntitlement.resolvedJourney(
                policy.getId(), policy.getPolicyCode(), policy.getVersion(),
                policy.getEffectiveFrom(), policy.getEffectiveTo(),
                row.getId(), gradeScale.getId(), gradeScale.getScaleCode(),
                journeyMode, travelCategory,
                row.getClassCode(), row.getClassLabel(),
                row.getFareBasis(), row.getFareLimit(), row.getConditions(),
                businessDate);
    }

    /**
     * General configurability check: does an active LTC TA/DA policy exist as of the given date,
     * and does the grade scale have ANY configured journey rows under it?
     * Used by the integration context when no specific mode/category is selected.
     */
    public LtcTadaEntitlement resolveGeneral(GradeScaleMaster gradeScale, LocalDate businessDate) {
        if (businessDate == null) return LtcTadaEntitlement.unresolved("Business date is required");
        if (gradeScale == null) {
            return LtcTadaEntitlement.unresolved("No grade scale assigned to employee");
        }
        List<TadaPolicy> policies = policyRepository.findActiveLtcPoliciesAsOf(businessDate);
        if (policies.isEmpty()) {
            return LtcTadaEntitlement.notConfigured();
        }
        if (policies.size() != 1) return LtcTadaEntitlement.unresolved("Ambiguous effective LTC TA/DA policy");
        // General context cannot establish admissibility without mode/category.
        // Specific mode/category admissibility is validated at submit/sanction.
        TadaPolicy policy = policies.get(0);
        return LtcTadaEntitlement.unresolved("Policy " + policy.getPolicyCode() + " requires selected journey mode/category");
    }

    /**
     * Tour-context counterpart of {@link #resolve}, scoped to {@code applicable_for_tour} rather than
     * {@code applicable_for_ltc} and to the Tour-policy lookup rather than the LTC one. Returns a
     * dedicated {@link TadaJourneyResolution} rather than {@link LtcTadaEntitlement} — that type is
     * LTC-shaped and consumed as-is by {@code LtcSanctionLedger}; reusing it here would misrepresent
     * provenance for Tour callers (TA2, the legacy {@code TadaClaim} path).
     */
    public TadaJourneyResolution resolveTour(
            GradeScaleMaster gradeScale,
            String journeyMode,
            String travelCategory,
            LocalDate businessDate) {

        if (gradeScale == null) {
            return TadaJourneyResolution.unresolved("No grade scale assigned to employee for the requested business date", businessDate);
        }
        if (journeyMode == null || journeyMode.isBlank()) {
            return TadaJourneyResolution.unresolved("Journey mode is required for entitlement resolution", businessDate);
        }
        if (travelCategory == null || travelCategory.isBlank()) {
            return TadaJourneyResolution.unresolved("Travel category is required for entitlement resolution", businessDate);
        }
        if (businessDate == null) {
            return TadaJourneyResolution.unresolved("Business date is required for entitlement resolution", businessDate);
        }

        List<TadaPolicy> policies = policyRepository.findActiveTourPoliciesAsOf(businessDate);
        if (policies.isEmpty()) {
            return TadaJourneyResolution.notConfigured(businessDate);
        }
        if (policies.size() != 1) {
            return TadaJourneyResolution.unresolved("Ambiguous effective Tour TA/DA policy", businessDate);
        }
        TadaPolicy policy = policies.get(0);

        Optional<TadaJourneyEntitlement> rowOpt = entitlementRepository
                .findByPolicy_IdAndGradeScale_IdAndJourneyModeAndTravelCategoryAndActiveAndApplicableForTour(
                        policy.getId(), gradeScale.getId(),
                        journeyMode, TravelClassMasterService.entitlementCategory(journeyMode, travelCategory), true, true);

        if (rowOpt.isEmpty()) {
            return TadaJourneyResolution.unresolved(
                    "No TA/DA journey entitlement configured for grade " + gradeScale.getScaleCode()
                    + ", mode " + journeyMode + ", category " + travelCategory
                    + " under policy " + policy.getPolicyCode(), businessDate);
        }

        TadaJourneyEntitlement row = rowOpt.get();
        if (!row.isAdmissible()) {
            return TadaJourneyResolution.nonAdmissible(
                    policy.getId(), policy.getPolicyCode(), policy.getVersion(),
                    policy.getEffectiveFrom(), policy.getEffectiveTo(),
                    row.getId(), gradeScale.getId(), gradeScale.getScaleCode(),
                    journeyMode, travelCategory,
                    row.getClassCode(), row.getClassLabel(), businessDate);
        }

        return TadaJourneyResolution.resolved(
                policy.getId(), policy.getPolicyCode(), policy.getVersion(),
                policy.getEffectiveFrom(), policy.getEffectiveTo(),
                row.getId(), gradeScale.getId(), gradeScale.getScaleCode(),
                journeyMode, travelCategory,
                row.getClassCode(), row.getClassLabel(),
                row.getFareBasis(), row.getFareLimit(), row.getConditions(),
                businessDate);
    }
}
