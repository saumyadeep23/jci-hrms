package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.LeaveLedgerEntry;
import in.gov.jci.hrms.entity.LeaveLedgerSource;
import org.springframework.data.jpa.repository.JpaRepository;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface LeaveLedgerEntryRepository extends JpaRepository<LeaveLedgerEntry, Long> {

    List<LeaveLedgerEntry> findByEmployeeId(Long employeeId);

    /** Idempotency guard - re-evaluating the same DailyAttendance row (e.g. a re-run after a punch correction) must never debit twice for it. */
    boolean existsByRelatedDailyAttendanceId(Long dailyAttendanceId);

    /** Used by AttendanceRegularizationService to find the original AUTO_LATE_DEDUCTION debit to reverse on an approved regularization. */
    Optional<LeaveLedgerEntry> findByRelatedDailyAttendanceId(Long dailyAttendanceId);

    /** The one automatic late-attendance debit of an attendance day (its linked reversal, if any, carries a different source so the lookup stays unique). */
    Optional<LeaveLedgerEntry> findByRelatedDailyAttendanceIdAndSource(Long dailyAttendanceId, LeaveLedgerSource source);

    /**
     * Database row lock on the (immutable) original debit - serialises every concurrent attempt to reverse the same penalty; uq_leave_ledger_reversal_once is the backstop.
     * A scalar FOR UPDATE on purpose: a JPA entity lock cannot be upgraded on an immutable entity already loaded in the session (open-in-view keeps the web request session
     * open across the controller pre-checks), whereas a row lock is independent of what the persistence context already holds.
     */
    @Query(value = "select id from leave_ledger_entries where id = :id for update", nativeQuery = true)
    Optional<Long> lockRow(@Param("id") Long id);

    @Query("select e.employee.id from LeaveLedgerEntry e where e.id = :id")
    Optional<Long> employeeIdOf(@Param("id") Long id);

    boolean existsByReversalOfId(Long originalEntryId);

    @Query("select e from LeaveLedgerEntry e where e.source = in.gov.jci.hrms.entity.LeaveLedgerSource.AUTO_LATE_DEDUCTION and e.employee.dataClassification = 'GENUINE' and e.entryDate between :from and :to order by e.entryDate desc, e.id desc")
    List<LeaveLedgerEntry> findLatePenalties(@Param("from") LocalDate from, @Param("to") LocalDate to, org.springframework.data.domain.Pageable page);

    @Query("select e from LeaveLedgerEntry e where e.source = in.gov.jci.hrms.entity.LeaveLedgerSource.AUTO_LATE_DEDUCTION and e.employee.dataClassification = 'GENUINE' and e.entryDate between :from and :to order by e.employee.id, e.entryDate, e.id")
    List<LeaveLedgerEntry> findLatePenaltiesInPeriod(@Param("from") LocalDate from, @Param("to") LocalDate to);

    @Query("select e from LeaveLedgerEntry e where e.source = in.gov.jci.hrms.entity.LeaveLedgerSource.AUTO_LATE_DEDUCTION and e.employee.id = :employeeId and e.entryDate between :from and :to order by e.entryDate desc, e.id desc")
    List<LeaveLedgerEntry> findLatePenaltiesOf(@Param("employeeId") Long employeeId, @Param("from") LocalDate from, @Param("to") LocalDate to, org.springframework.data.domain.Pageable page);

    List<LeaveLedgerEntry> findByReversalOfIdIn(java.util.Collection<Long> originalEntryIds);

    /** Used by ElAccrualService's EOL-proxy deduction (LWP debits are written with source = AUTO_LATE_DEDUCTION). */
    List<LeaveLedgerEntry> findByEmployeeIdAndSourceAndEntryDateBetween(
            Long employeeId, LeaveLedgerSource source, LocalDate entryDateFrom, LocalDate entryDateTo);

    /** Highest posted ledger id for the employee across the given leave types - the statutory ledger boundary used by terminal settlement stale-snapshot protection. */
    @Query("select coalesce(max(e.id), 0) from LeaveLedgerEntry e where e.employee.id = :employeeId and e.leaveType.id in :leaveTypeIds")
    Long maxEntryId(@Param("employeeId") Long employeeId, @Param("leaveTypeIds") java.util.Collection<Long> leaveTypeIds);
}
