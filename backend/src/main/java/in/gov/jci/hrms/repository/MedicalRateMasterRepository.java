package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.MedicalRateCategory;
import in.gov.jci.hrms.entity.MedicalRateMaster;
import in.gov.jci.hrms.entity.MedicalRateMasterStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface MedicalRateMasterRepository extends JpaRepository<MedicalRateMaster, Long> {

    Page<MedicalRateMaster> findByStatus(MedicalRateMasterStatus status, Pageable pageable);

    Page<MedicalRateMaster> findByCategory(MedicalRateCategory category, Pageable pageable);

    /**
     * The single ACTIVE row for an exact key, regardless of its effective window - used only by
     * {@code MedicalRateMasterService.approve()} to find the row a new approval supersedes (system
     * bookkeeping: "which row is the system's current ACTIVE record for this key", not "which row
     * applies to a specific claim's service date" - see {@link #findActiveExact} for that).
     */
    @Query("select m from MedicalRateMaster m where m.category = :category and m.itemCode = :itemCode "
            + "and m.status = 'ACTIVE' and ((:gradeScaleId is null and m.gradeScale is null) or m.gradeScale.id = :gradeScaleId)")
    Optional<MedicalRateMaster> findActiveExactIgnoringEffectiveDate(@Param("category") MedicalRateCategory category,
                                                                      @Param("itemCode") String itemCode,
                                                                      @Param("gradeScaleId") Long gradeScaleId);

    /**
     * The single ACTIVE row for an exact (category, itemCode, gradeScaleId) key that is actually
     * effective as of {@code asOf} (the claim line's own service date, not today's wall-clock date -
     * see MedicalClaimAdmissibilityService). Part A independent verification (V261) fixed this
     * query: it previously matched ANY status='ACTIVE' row regardless of effective_from/effective_to,
     * so a not-yet-effective or already-expired rate could still be applied. The partial unique
     * index on (category, item_code, grade_scale_id) WHERE status='ACTIVE' still guarantees at most
     * one candidate - this filter can only turn a wrong match into a correct no-match.
     */
    @Query("select m from MedicalRateMaster m where m.category = :category and m.itemCode = :itemCode "
            + "and m.status = 'ACTIVE' and ((:gradeScaleId is null and m.gradeScale is null) or m.gradeScale.id = :gradeScaleId) "
            + "and m.effectiveFrom <= :asOf and (m.effectiveTo is null or m.effectiveTo >= :asOf)")
    Optional<MedicalRateMaster> findActiveExact(@Param("category") MedicalRateCategory category,
                                                 @Param("itemCode") String itemCode,
                                                 @Param("gradeScaleId") Long gradeScaleId,
                                                 @Param("asOf") LocalDate asOf);

    /**
     * ACTIVE rows applicable to an employee's grade scale (grade-specific first, then
     * applies-to-all), as of a given date, matching the item name (case-insensitive, partial).
     * Mirrors TadaRateMasterRepository.findApplicablePublishedRate's effective-dating shape.
     */
    @Query("select m from MedicalRateMaster m where m.category = :category and m.status = 'ACTIVE' "
            + "and (m.gradeScale is null or m.gradeScale.id = :gradeScaleId) "
            + "and m.effectiveFrom <= :asOf and (m.effectiveTo is null or m.effectiveTo >= :asOf) "
            + "and (:term is null or lower(m.itemName) like lower(concat('%', :term, '%'))) "
            + "order by (case when m.gradeScale is null then 1 else 0 end), m.itemName")
    List<MedicalRateMaster> searchApplicable(@Param("category") MedicalRateCategory category,
                                              @Param("gradeScaleId") Long gradeScaleId,
                                              @Param("asOf") LocalDate asOf,
                                              @Param("term") String term);

    List<MedicalRateMaster> findByCategoryAndItemCodeOrderByVersionDesc(MedicalRateCategory category, String itemCode);
}
