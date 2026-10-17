package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.LtcPolicyRule;
import in.gov.jci.hrms.entity.LtcRuleStatus;
import in.gov.jci.hrms.entity.LtcRuleType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface LtcPolicyRuleRepository extends JpaRepository<LtcPolicyRule, Long> {

    List<LtcPolicyRule> findByRuleCodeOrderByVersionDesc(String ruleCode);

    Optional<LtcPolicyRule> findByRuleCodeAndVersion(String ruleCode, int version);

    /** Returns only ACTIVE rules effective on the given date, for the given rule code. */
    @Query("""
            SELECT r FROM LtcPolicyRule r
            WHERE r.ruleCode = :ruleCode
            AND r.status = 'ACTIVE'
            AND r.effectiveFrom <= :asOf
            AND (r.effectiveTo IS NULL OR r.effectiveTo >= :asOf)
            ORDER BY r.effectiveFrom DESC
            """)
    List<LtcPolicyRule> findEffectiveByCode(@Param("ruleCode") String ruleCode, @Param("asOf") LocalDate asOf);

    /** Returns all ACTIVE rules of a given type effective on the given date. */
    @Query("""
            SELECT r FROM LtcPolicyRule r
            WHERE r.ruleType = :ruleType
            AND r.status = 'ACTIVE'
            AND r.effectiveFrom <= :asOf
            AND (r.effectiveTo IS NULL OR r.effectiveTo >= :asOf)
            ORDER BY r.effectiveFrom DESC
            """)
    List<LtcPolicyRule> findEffectiveByType(@Param("ruleType") LtcRuleType ruleType, @Param("asOf") LocalDate asOf);

    Page<LtcPolicyRule> findByRuleTypeAndStatus(LtcRuleType ruleType, LtcRuleStatus status, Pageable pageable);

    Page<LtcPolicyRule> findByStatus(LtcRuleStatus status, Pageable pageable);
}
