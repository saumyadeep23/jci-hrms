package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.BasicPayIncrementBatch;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BasicPayIncrementBatchRepository extends JpaRepository<BasicPayIncrementBatch, Long> {

    /** Batch Run History listing - descending run-date, optional increment month/year and employee-code filters. */
    @Query(value = "SELECT DISTINCT b FROM BasicPayIncrementBatch b LEFT JOIN BasicPayIncrementBatchItem i ON i.batch = b "
            + "WHERE (:incrementMonth IS NULL OR b.incrementMonth = :incrementMonth) "
            + "AND (:incrementYear IS NULL OR b.incrementYear = :incrementYear) "
            + "AND (:employeeCode IS NULL OR i.employee.employeeCode = :employeeCode) "
            + "ORDER BY b.runAt DESC",
            countQuery = "SELECT COUNT(DISTINCT b) FROM BasicPayIncrementBatch b LEFT JOIN BasicPayIncrementBatchItem i ON i.batch = b "
                    + "WHERE (:incrementMonth IS NULL OR b.incrementMonth = :incrementMonth) "
                    + "AND (:incrementYear IS NULL OR b.incrementYear = :incrementYear) "
                    + "AND (:employeeCode IS NULL OR i.employee.employeeCode = :employeeCode)")
    Page<BasicPayIncrementBatch> search(@Param("incrementMonth") Integer incrementMonth,
                                         @Param("incrementYear") Integer incrementYear,
                                         @Param("employeeCode") String employeeCode,
                                         Pageable pageable);
}
