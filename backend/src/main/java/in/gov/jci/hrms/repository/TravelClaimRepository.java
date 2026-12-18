package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.TravelClaim;
import in.gov.jci.hrms.entity.TravelClaimStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface TravelClaimRepository extends JpaRepository<TravelClaim, Long> {

    List<TravelClaim> findByEmployeeIdOrderByCreatedAtDesc(Long employeeId);

    Optional<TravelClaim> findByTourRequestId(Long tourRequestId);

    Optional<TravelClaim> findBySubmitIdempotencyKey(String key);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM TravelClaim c WHERE c.id = :id")
    Optional<TravelClaim> findByIdForUpdate(@Param("id") Long id);

    @Query(value = "SELECT nextval('travel_claim_ref_seq')", nativeQuery = true)
    long nextClaimRefSeq();

    /** TA4 HR Bill Receipt workspace: claims in a receipt-visible status, with employee/office/designation eagerly fetched to avoid N+1. */
    @Query("SELECT c FROM TravelClaim c JOIN FETCH c.employee e LEFT JOIN FETCH e.regionalOffice LEFT JOIN FETCH e.designation "
            + "WHERE c.status IN :statuses ORDER BY c.submittedAt DESC")
    List<TravelClaim> findForPhysicalBillWorkspace(@Param("statuses") Collection<TravelClaimStatus> statuses);

    /** TA5 Finance Bill Examination workspace: claims in a Finance-visible status, same eager-fetch shape as the TA4 query above. */
    @Query("SELECT c FROM TravelClaim c JOIN FETCH c.employee e LEFT JOIN FETCH e.regionalOffice LEFT JOIN FETCH e.designation "
            + "WHERE c.status IN :statuses ORDER BY c.submittedAt DESC")
    List<TravelClaim> findForFinanceWorkspace(@Param("statuses") Collection<TravelClaimStatus> statuses);
}
