package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.TadaPolicy;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;

public interface TadaPolicyRepository extends JpaRepository<TadaPolicy, Long> {

    /**
     * Returns all ACTIVE, LTC-applicable policies whose effective window covers asOf,
     * ordered most-recently-effective first.
     */
    @Query("SELECT p FROM TadaPolicy p " +
           "WHERE p.status = 'ACTIVE' " +
           "  AND p.applicableTo IN ('BOTH', 'LTC') " +
           "  AND p.effectiveFrom <= :asOf " +
           "  AND (p.effectiveTo IS NULL OR p.effectiveTo >= :asOf) " +
           "ORDER BY p.effectiveFrom DESC")
    List<TadaPolicy> findActiveLtcPoliciesAsOf(@Param("asOf") LocalDate asOf);

    /**
     * Returns all ACTIVE policies applicable to general tour TA/DA (i.e. not LTC-exclusive)
     * whose effective window covers asOf, ordered most-recently-effective first.
     */
    @Query("SELECT p FROM TadaPolicy p " +
           "WHERE p.status = 'ACTIVE' " +
           "  AND p.applicableTo <> 'LTC' " +
           "  AND p.effectiveFrom <= :asOf " +
           "  AND (p.effectiveTo IS NULL OR p.effectiveTo >= :asOf) " +
           "ORDER BY p.effectiveFrom DESC")
    List<TadaPolicy> findActiveTourPoliciesAsOf(@Param("asOf") LocalDate asOf);

    List<TadaPolicy> findAllByOrderByEffectiveFromDesc();
}
