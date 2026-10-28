package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.CeaClaimStatus;
import in.gov.jci.hrms.entity.CeaClaimType;
import in.gov.jci.hrms.entity.EmployeeCeaClaim;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface EmployeeCeaClaimRepository extends JpaRepository<EmployeeCeaClaim, Long>, JpaSpecificationExecutor<EmployeeCeaClaim> {

    boolean existsByClaimNo(String claimNo);

    List<EmployeeCeaClaim> findByEmployeeId(Long employeeId);

    /** Mirrors MedicalClaimRepository.findByIdForUpdate - closes the same concurrent-pickup race for decideCeaClaimChannel(). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from EmployeeCeaClaim c where c.id = :id")
    Optional<EmployeeCeaClaim> findByIdForUpdate(@Param("id") Long id);

    /** PayrollBatchComputationService.processBatch()'s per-employee pickup - matches idx_cea_claims_payroll_pickup exactly. */
    @Query("SELECT c FROM EmployeeCeaClaim c WHERE c.employee.id = :employeeId AND c.claimStatus = 'BILL_PASSED' AND c.payrollProcessed = false")
    List<EmployeeCeaClaim> findPendingPayrollDisbursement(@Param("employeeId") Long employeeId);

    /** CeaClaimService's 2-child-per-academic-year rule - excludes REJECTED claims (a rejected claim never occupied one of the two slots). */
    List<EmployeeCeaClaim> findByEmployeeIdAndAcademicYearAndClaimStatusNot(Long employeeId, String academicYear, CeaClaimStatus status);

    /** CeaClaimController's HR "pending verification" (SUBMITTED) and Finance "pending bill passing" (VERIFIED) queues - mirrors EmployeeMovementRecordRepository.findByMovementStatusOrderByCreatedAtAsc's own "Pending X" pattern. */
    List<EmployeeCeaClaim> findByClaimStatusOrderByCreatedAtAsc(CeaClaimStatus claimStatus);

    /** CeaClaimController's officer-facing "History / Log" view - every claim regardless of status, most recent first. */
    List<EmployeeCeaClaim> findAllByOrderByCreatedAtDesc();

    /** Employee Claims & Bill Workspace's payment-ready inbox - every bill-passed claim across all employees, not yet picked up by a payroll batch. */
    List<EmployeeCeaClaim> findByClaimStatusAndPayrollProcessedFalse(CeaClaimStatus claimStatus);

    /** Overlap guard: same dependent + same benefit type + same academic year, any non-REJECTED claim - period overlap itself is checked in Java (BigDecimal/LocalDate comparisons don't belong in a derived query name). */
    List<EmployeeCeaClaim> findByDependentIdAndClaimTypeAndAcademicYearAndClaimStatusNot(
            Long dependentId, CeaClaimType claimType, String academicYear, CeaClaimStatus status);

    /** Employee Eligibility tab's per-dependent "academic-year usage" - every claim (including REJECTED, for transparency) for one dependent in one academic year. */
    List<EmployeeCeaClaim> findByDependentIdAndAcademicYear(Long dependentId, String academicYear);

    /** Claim Register tab: academic year / regional office / status / free-text search, all optional. */
    @Query("SELECT c FROM EmployeeCeaClaim c WHERE " +
            "(:academicYear IS NULL OR c.academicYear = :academicYear) AND " +
            "(:regionalOfficeId IS NULL OR c.employee.regionalOffice.id = :regionalOfficeId) AND " +
            "(:status IS NULL OR c.claimStatus = :status) AND " +
            "(:search IS NULL OR :search = '' OR " +
            "   LOWER(c.employee.fullName) LIKE LOWER(CONCAT('%', :search, '%')) OR " +
            "   LOWER(c.employee.employeeCode) LIKE LOWER(CONCAT('%', :search, '%')) OR " +
            "   LOWER(c.dependent.name) LIKE LOWER(CONCAT('%', :search, '%')) OR " +
            "   LOWER(c.claimNo) LIKE LOWER(CONCAT('%', :search, '%'))) " +
            "ORDER BY c.createdAt DESC")
    List<EmployeeCeaClaim> searchForRegister(@Param("academicYear") String academicYear,
                                              @Param("regionalOfficeId") Long regionalOfficeId,
                                              @Param("status") CeaClaimStatus status,
                                              @Param("search") String search);
}
