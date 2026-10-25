package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.PayrollSalarySlipDispatchRecipient;
import in.gov.jci.hrms.entity.PayrollSalarySlipRecipientStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface PayrollSalarySlipDispatchRecipientRepository extends JpaRepository<PayrollSalarySlipDispatchRecipient, Long> {

    Page<PayrollSalarySlipDispatchRecipient> findByJob_Id(Long jobId, Pageable pageable);

    List<PayrollSalarySlipDispatchRecipient> findByJob_IdAndStatus(Long jobId, PayrollSalarySlipRecipientStatus status);

    /** Always an absolute recompute, never an incremental delta - see PayrollSalarySlipDispatchService#processOneRecipient's own comment on why: a retry can flip a recipient FAILED->SENT or vice versa, and a +1/-1 delta would double-count or under-count across repeated retries. */
    long countByJob_IdAndStatus(Long jobId, PayrollSalarySlipRecipientStatus status);
}
