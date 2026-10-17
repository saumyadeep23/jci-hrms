package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.LateCondonationCycle;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface LateCondonationCycleRepository extends JpaRepository<LateCondonationCycle, Long> {
    /** Every state change of a cycle (and every batch decision / posting) serialises on this row lock. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from LateCondonationCycle c where c.id = :id")
    Optional<LateCondonationCycle> findForUpdate(@Param("id") Long id);

    Optional<LateCondonationCycle> findByPayrollYearAndPayrollMonth(int year, int month);

    boolean existsByPeriodStartLessThanEqualAndPeriodEndGreaterThanEqual(java.time.LocalDate start, java.time.LocalDate end);

    List<LateCondonationCycle> findAllByOrderByPeriodStartDesc();
}
