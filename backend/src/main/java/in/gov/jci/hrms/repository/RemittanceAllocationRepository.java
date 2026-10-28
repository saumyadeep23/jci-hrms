package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.RemittanceAllocation;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface RemittanceAllocationRepository extends JpaRepository<RemittanceAllocation, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from RemittanceAllocation a where a.id = :id")
    Optional<RemittanceAllocation> findForUpdate(@Param("id") Long id);

    /**
     * Existence check only - the authoritative duplicate-allocation guard is
     * {@code uq_remittance_allocation_reserved} (a DB-level partial unique index), not this query; a
     * concurrent race between two callers is resolved by the index itself, with the loser's INSERT
     * failing on a constraint violation that {@code RemittanceService} catches and translates. This
     * method exists only to produce a clean pre-check error message in the common (non-racing) case.
     */
    @Query("select a from RemittanceAllocation a where a.sourceType = :sourceType and a.sourceId = :sourceId and a.status = 'RESERVED'")
    Optional<RemittanceAllocation> findReserved(@Param("sourceType") String sourceType, @Param("sourceId") Long sourceId);

    /** Ready-for-payment listings filter these out in Java - fine at this phase's expected volumes (mirrors ClaimsBillWorkspaceService.listPaymentReady()'s own un-paginated List pattern). */
    @Query("select a.sourceId from RemittanceAllocation a where a.sourceType = :sourceType and a.status = 'RESERVED'")
    List<Long> findReservedSourceIds(@Param("sourceType") String sourceType);
}
