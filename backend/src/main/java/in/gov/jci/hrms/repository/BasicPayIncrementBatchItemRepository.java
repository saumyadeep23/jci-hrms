package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.BasicPayIncrementBatchItem;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface BasicPayIncrementBatchItemRepository extends JpaRepository<BasicPayIncrementBatchItem, Long> {

    /** Batch Run History drill-down - employee-wise effected list for one batch. */
    List<BasicPayIncrementBatchItem> findByBatch_IdOrderByEmployee_EmployeeCodeAsc(Long batchId);
}
