package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.LatePenaltyReversalRequest;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface LatePenaltyReversalRequestRepository extends JpaRepository<LatePenaltyReversalRequest, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from LatePenaltyReversalRequest r where r.id = :id")
    Optional<LatePenaltyReversalRequest> findForUpdate(@Param("id") Long id);

    /** Scalar on purpose: pre-checks must not pull the row into the (open-in-view) session before the locking read of a decision. */
    @Query("select r.employee.id from LatePenaltyReversalRequest r where r.id = :id")
    Optional<Long> employeeIdOf(@Param("id") Long id);

    List<LatePenaltyReversalRequest> findByEmployeeIdOrderByIdDesc(Long employeeId);

    List<LatePenaltyReversalRequest> findByDesignatedApproverIdAndStatus(Long designatedApproverId, LatePenaltyReversalRequest.Status status);

    List<LatePenaltyReversalRequest> findByOriginalLedgerEntryIdIn(java.util.Collection<Long> originalLedgerEntryIds);

    List<LatePenaltyReversalRequest> findByOriginalLedgerEntryIdOrderByIdAsc(Long originalLedgerEntryId);
}
