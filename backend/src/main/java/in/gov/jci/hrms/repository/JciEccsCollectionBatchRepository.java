package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.JciEccsCollectionBatch;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

import in.gov.jci.hrms.entity.JciEccsCollectionBatchStatus;

public interface JciEccsCollectionBatchRepository extends JpaRepository<JciEccsCollectionBatch, Long> {

    Optional<JciEccsCollectionBatch> findByPayrollRunId(String payrollRunId);
    Optional<JciEccsCollectionBatch> findBySalaryYearAndSalaryMonthAndBatchStatus(int salaryYear, int salaryMonth, JciEccsCollectionBatchStatus batchStatus);
    Optional<JciEccsCollectionBatch> findBySalaryYearAndSalaryMonth(int salaryYear, int salaryMonth);
}
