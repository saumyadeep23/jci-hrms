package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.LtcEntitlementLedger;
import in.gov.jci.hrms.entity.LtcEntitlementStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface LtcEntitlementLedgerRepository extends JpaRepository<LtcEntitlementLedger, Long> {

    Optional<LtcEntitlementLedger> findByGenerationKey(String generationKey);

    List<LtcEntitlementLedger> findByEmployee_IdOrderByOriginalValidityStartAsc(Long employeeId);

    List<LtcEntitlementLedger> findByEmployee_IdAndStatus(Long employeeId, LtcEntitlementStatus status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT e FROM LtcEntitlementLedger e WHERE e.id = :id")
    Optional<LtcEntitlementLedger> findByIdForUpdate(@Param("id") Long id);

    @Query("""
        SELECT e FROM LtcEntitlementLedger e
        WHERE e.employee.id = :employeeId
          AND e.status = :status
          AND e.regime = 'ORDINARY'
          AND e.subBlockStartYear = :subBlockStartYear
          AND e.entitlementType = :entitlementType
        """)
    Optional<LtcEntitlementLedger> findAvailableOrdinary(
            @Param("employeeId") Long employeeId,
            @Param("subBlockStartYear") int subBlockStartYear,
            @Param("entitlementType") String entitlementType,
            @Param("status") LtcEntitlementStatus status);

    @Query("""
        SELECT e FROM LtcEntitlementLedger e
        WHERE e.employee.id = :employeeId
          AND e.status = :status
          AND e.regime = 'FRESH_RECRUIT'
          AND e.freshRecruitServiceYear = :serviceYear
        """)
    Optional<LtcEntitlementLedger> findAvailableFreshRecruit(
            @Param("employeeId") Long employeeId,
            @Param("serviceYear") int serviceYear,
            @Param("status") LtcEntitlementStatus status);

    /**
     * All entitlements in the given status whose EFFECTIVE validity end has passed — i.e. the
     * later of ordinary carry-forward and Government-extension dates (either may be null),
     * else the original end. Mirrors LtcEntitlementLedger#effectiveValidityEnd() in SQL.
     */
    @Query("""
        SELECT e FROM LtcEntitlementLedger e
        WHERE e.employee.id = :employeeId
          AND e.status = :status
          AND :asOf > (CASE
                WHEN e.carryForwardValidityEnd IS NOT NULL AND e.govtExtensionValidityEnd IS NOT NULL
                     AND e.carryForwardValidityEnd > e.govtExtensionValidityEnd THEN e.carryForwardValidityEnd
                WHEN e.carryForwardValidityEnd IS NOT NULL AND e.govtExtensionValidityEnd IS NOT NULL
                     THEN e.govtExtensionValidityEnd
                WHEN e.carryForwardValidityEnd IS NOT NULL THEN e.carryForwardValidityEnd
                WHEN e.govtExtensionValidityEnd IS NOT NULL THEN e.govtExtensionValidityEnd
                ELSE e.originalValidityEnd
              END)
        """)
    List<LtcEntitlementLedger> findExpirableEntitlements(
            @Param("employeeId") Long employeeId,
            @Param("asOf") LocalDate asOf,
            @Param("status") LtcEntitlementStatus status);
}
