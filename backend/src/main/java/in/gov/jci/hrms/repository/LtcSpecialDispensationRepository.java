package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.LtcAuthorityStatus;
import in.gov.jci.hrms.entity.LtcSpecialDispensation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface LtcSpecialDispensationRepository extends JpaRepository<LtcSpecialDispensation, Long> {

    Optional<LtcSpecialDispensation> findBySchemeRef(String schemeRef);

    /** Returns active dispensations whose effective window includes the given date. */
    @Query("""
            SELECT d FROM LtcSpecialDispensation d
            WHERE d.status = 'ACTIVE'
            AND d.effectiveFrom <= :asOf
            AND d.effectiveTo >= :asOf
            ORDER BY d.effectiveFrom DESC
            """)
    List<LtcSpecialDispensation> findActiveAsOf(@Param("asOf") LocalDate asOf);

    /** Returns dispensations that have passed their effective_to but are still marked ACTIVE (for expiry sweep). */
    @Query("""
            SELECT d FROM LtcSpecialDispensation d
            WHERE d.status = 'ACTIVE'
            AND d.effectiveTo < :today
            """)
    List<LtcSpecialDispensation> findExpiredButStillActive(@Param("today") LocalDate today);
}
