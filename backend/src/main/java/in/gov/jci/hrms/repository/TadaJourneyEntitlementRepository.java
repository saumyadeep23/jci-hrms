package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.TadaJourneyEntitlement;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface TadaJourneyEntitlementRepository extends JpaRepository<TadaJourneyEntitlement, Long> {

    /**
     * Returns the single journey entitlement row for (policy, grade, mode, category)
     * filtered to active and LTC-applicable rows only.
     */
    Optional<TadaJourneyEntitlement> findByPolicy_IdAndGradeScale_IdAndJourneyModeAndTravelCategoryAndActiveAndApplicableForLtc(
            Long policyId, Long gradeScaleId,
            String journeyMode, String travelCategory,
            boolean active, boolean applicableForLtc);

    /**
     * Tour-context counterpart of the LTC lookup above, scoped by {@code applicable_for_tour} rather
     * than {@code applicable_for_ltc} - used by {@code TadaJourneyEntitlementAdapter.resolveTour}.
     */
    Optional<TadaJourneyEntitlement> findByPolicy_IdAndGradeScale_IdAndJourneyModeAndTravelCategoryAndActiveAndApplicableForTour(
            Long policyId, Long gradeScaleId,
            String journeyMode, String travelCategory,
            boolean active, boolean applicableForTour);

    /**
     * General (non-LTC) tour TA/DA entitlement rows for a grade under a policy - used by the
     * employee self-service entitlement view and the HR governance console, scoped by
     * applicable_for_tour rather than applicable_for_ltc.
     */
    List<TadaJourneyEntitlement> findByPolicy_IdAndGradeScale_IdAndActiveAndApplicableForTour(
            Long policyId, Long gradeScaleId, boolean active, boolean applicableForTour);

    List<TadaJourneyEntitlement> findByPolicy_Id(Long policyId);
}
