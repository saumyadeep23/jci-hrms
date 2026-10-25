package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.PayrollSalarySlipDispatchJob;
import in.gov.jci.hrms.entity.PayrollSalarySlipDispatchStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;

public interface PayrollSalarySlipDispatchJobRepository extends JpaRepository<PayrollSalarySlipDispatchJob, Long> {

    java.util.List<PayrollSalarySlipDispatchJob> findByBatch_IdOrderByCreatedAtDesc(Long batchId);

    /** Duplicate-dispatch prevention (Payroll Workspace enterprise-readiness pass) - a batch may have at most one QUEUED/IN_PROGRESS job of a given jobType at a time. */
    boolean existsByBatch_IdAndJobTypeAndStatusIn(Long batchId, String jobType, Collection<PayrollSalarySlipDispatchStatus> statuses);
}
