package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.LeaveApplication;
import in.gov.jci.hrms.entity.LeaveApplicationStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

import java.time.LocalDate;
import java.util.List;

public interface LeaveApplicationRepository extends JpaRepository<LeaveApplication, Long>, org.springframework.data.jpa.repository.JpaSpecificationExecutor<LeaveApplication> {

    /** Workbench inbox page: applicant and leave type loaded with the page (no per-row lazy loads). */
    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"employee", "leaveType"})
    org.springframework.data.domain.Page<LeaveApplication> findAll(org.springframework.data.jpa.domain.Specification<LeaveApplication> spec, org.springframework.data.domain.Pageable pageable);

    /** Batched form of findConflicting: the given people's applications in the given statuses overlapping the period (Link Officer availability). */
    @Query("select a from LeaveApplication a join fetch a.leaveType where a.employee.id in :employeeIds and a.status in :statuses and a.startDate <= :endDate and a.endDate >= :startDate")
    List<LeaveApplication> findConflictingForEmployees(@Param("employeeIds") java.util.Collection<Long> employeeIds, @Param("startDate") LocalDate startDate,
            @Param("endDate") LocalDate endDate, @Param("statuses") java.util.Collection<LeaveApplicationStatus> statuses);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from LeaveApplication a where a.id = :id")
    java.util.Optional<LeaveApplication> findForUpdate(@Param("id") Long id);

    List<LeaveApplication> findByEmployeeId(Long employeeId);

    boolean existsByConvertedFromApplicationId(Long convertedFromApplicationId);

    @Query("select coalesce(sum(a.totalDays),0) from LeaveApplication a where a.employee.id=:employeeId "
            + "and a.commutedCategory=in.gov.jci.hrms.entity.CommutedLeaveCategory.STUDY_PUBLIC_INTEREST "
            + "and a.status=in.gov.jci.hrms.entity.LeaveApplicationStatus.APPROVED")
    java.math.BigDecimal sumSanctionedStudyCommutedDays(@Param("employeeId") Long employeeId);

    @Query("select a from LeaveApplication a where a.employee.id = :employeeId "
            + "and a.status in :statuses and a.startDate <= :endDate and a.endDate >= :startDate")
    List<LeaveApplication> findConflicting(@Param("employeeId") Long employeeId,
            @Param("startDate") LocalDate startDate, @Param("endDate") LocalDate endDate,
            @Param("statuses") java.util.Collection<LeaveApplicationStatus> statuses);

    /** Any sanctioned application whose [startDate, endDate] span covers the given date. */
    List<LeaveApplication> findByEmployeeIdAndStatusAndStartDateLessThanEqualAndEndDateGreaterThanEqual(
            Long employeeId, LeaveApplicationStatus status, LocalDate date1, LocalDate date2);

    /** Sanctioned applications ending on this date - used to detect a new application starting the very next day (contiguous-CL rule). */
    List<LeaveApplication> findByEmployeeIdAndStatusAndEndDate(Long employeeId, LeaveApplicationStatus status, LocalDate endDate);

    /** Sanctioned applications starting on this date - used to detect a new application ending the day before (contiguous-CL rule). */
    List<LeaveApplication> findByEmployeeIdAndStatusAndStartDate(Long employeeId, LeaveApplicationStatus status, LocalDate startDate);
}
