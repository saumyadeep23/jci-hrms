package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.LeaveLinkOfficerAssignment;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface LeaveLinkOfficerAssignmentRepository extends JpaRepository<LeaveLinkOfficerAssignment, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE) @Query("select a from LeaveLinkOfficerAssignment a where a.id = :id")
    Optional<LeaveLinkOfficerAssignment> findForUpdate(@Param("id") Long id);

    @Query("select a from LeaveLinkOfficerAssignment a where a.leaveApplication.id = :leaveId and a.status in ('ACTIVE','REVALIDATION_REQUIRED')")
    Optional<LeaveLinkOfficerAssignment> findLiveByLeave(@Param("leaveId") Long leaveId);

    @Query("select a from LeaveLinkOfficerAssignment a where a.leaveApplication.id in :leaveIds and a.status in ('ACTIVE','REVALIDATION_REQUIRED')")
    List<LeaveLinkOfficerAssignment> findLiveByLeaves(@Param("leaveIds") Collection<Long> leaveIds);

    List<LeaveLinkOfficerAssignment> findByLeaveApplicationIdOrderByIdAsc(Long leaveApplicationId);

    /** Live assignments held BY these people (as Link Officer) overlapping the period, excluding the leave being decided. */
    @Query("select a from LeaveLinkOfficerAssignment a where a.linkOfficer.id in :officerIds and a.status in ('ACTIVE','REVALIDATION_REQUIRED') "
            + "and a.effectiveFrom <= :to and a.effectiveTo >= :from and a.leaveApplication.id <> :excludeLeaveId")
    List<LeaveLinkOfficerAssignment> findLiveOverlapping(@Param("officerIds") Collection<Long> officerIds, @Param("from") LocalDate from, @Param("to") LocalDate to,
                                                         @Param("excludeLeaveId") Long excludeLeaveId);

    /** The Link Officer's own inbox: live assignments intimated to them that have not yet ended. */
    @Query("select a from LeaveLinkOfficerAssignment a where a.linkOfficer.id = :officerId and a.status in ('ACTIVE','REVALIDATION_REQUIRED') order by a.effectiveFrom")
    List<LeaveLinkOfficerAssignment> findLiveForOfficer(@Param("officerId") Long officerId);
}
