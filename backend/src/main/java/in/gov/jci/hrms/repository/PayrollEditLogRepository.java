package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.PayrollEditLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface PayrollEditLogRepository extends JpaRepository<PayrollEditLog, Long> {

    List<PayrollEditLog> findByRecord_TranIdOrderByEditedAtDesc(Long tranId);

    /** Payroll Workspace Review & Edit / History & Audit tabs' batch-wide audit trail (V242 wiring - PayrollEditLog itself is unchanged, V78). */
    Page<PayrollEditLog> findByBatch_IdOrderByEditedAtDesc(Long batchId, Pageable pageable);
}
