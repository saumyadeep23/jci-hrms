package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.LeaveFinancialRevision;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface LeaveFinancialRevisionRepository extends JpaRepository<LeaveFinancialRevision,Long> {
 Optional<LeaveFinancialRevision> findBySourceTypeAndSourceIdAndArrearTypeAndRevisionRef(String sourceType,Long sourceId,String arrearType,String revisionRef);
 List<LeaveFinancialRevision> findBySourceTypeAndSourceIdOrderByIdAsc(String sourceType,Long sourceId);
 List<LeaveFinancialRevision> findByFinancialEventIdIn(Collection<Long> eventIds);
 /** Finance work-list, newest first, optionally narrowed by status. */
 List<LeaveFinancialRevision> findByStatusInOrderByIdDesc(Collection<in.gov.jci.hrms.entity.LeaveFinancialRevisionStatus> statuses);
 @Lock(LockModeType.PESSIMISTIC_WRITE) @Query("select r from LeaveFinancialRevision r where r.id=:id")
 Optional<LeaveFinancialRevision> findForUpdate(@Param("id") Long id);
}
