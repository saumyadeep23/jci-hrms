package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.RpPromotionRuleSet;
import in.gov.jci.hrms.entity.RpRuleSetStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface RpPromotionRuleSetRepository extends JpaRepository<RpPromotionRuleSet, Long> {

    boolean existsByRuleSetCode(String ruleSetCode);

    Optional<RpPromotionRuleSet> findByRuleSetCode(String ruleSetCode);

    @Query("SELECT r FROM RpPromotionRuleSet r WHERE (:status IS NULL OR r.status = :status) ORDER BY r.effectiveFrom DESC")
    Page<RpPromotionRuleSet> search(@Param("status") RpRuleSetStatus status, Pageable pageable);

    /** Active approved rules for one exact promotion-path and organisational scope. */
    @Query("""
            SELECT r FROM RpPromotionRuleSet r
            WHERE r.feederGroup.id = :feederGroupId
              AND r.targetGroup.id = :targetGroupId
              AND ((:departmentId IS NULL AND r.department IS NULL) OR r.department.id = :departmentId)
              AND ((:roId IS NULL AND r.regionalOffice IS NULL) OR r.regionalOffice.id = :roId)
              AND ((:dpcId IS NULL AND r.dpc IS NULL) OR r.dpc.id = :dpcId)
              AND r.status = 'ACTIVE'
              AND r.effectiveFrom <= :onDate
              AND (r.effectiveTo IS NULL OR r.effectiveTo >= :onDate)
            ORDER BY r.effectiveFrom DESC
            """)
    List<RpPromotionRuleSet> findActiveForPath(@Param("feederGroupId") Long feederGroupId,
                                                @Param("targetGroupId") Long targetGroupId,
                                                @Param("departmentId") Long departmentId,
                                                @Param("roId") Long roId,
                                                @Param("dpcId") Long dpcId,
                                                @Param("onDate") LocalDate onDate);

    /** Active rules for a path in any scope; used only to distinguish a scope mismatch from no rule. */
    @Query("""
            SELECT r FROM RpPromotionRuleSet r
            WHERE r.feederGroup.id = :feederGroupId
              AND r.targetGroup.id = :targetGroupId
              AND r.status = 'ACTIVE'
              AND r.effectiveFrom <= :onDate
              AND (r.effectiveTo IS NULL OR r.effectiveTo >= :onDate)
            """)
    List<RpPromotionRuleSet> findActiveForPathAnyScope(@Param("feederGroupId") Long feederGroupId,
                                                        @Param("targetGroupId") Long targetGroupId,
                                                        @Param("onDate") LocalDate onDate);
}
