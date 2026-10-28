package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.RemittancePayrollBatchSnapshot;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

public interface RemittancePayrollBatchSnapshotRepository extends JpaRepository<RemittancePayrollBatchSnapshot, Long> {

    Optional<RemittancePayrollBatchSnapshot> findByPayrollBatchId(Long payrollBatchId);

    /** Native insert into the plain join table - no mapped entity, see RemittancePayrollBatchSnapshot's own javadoc. */
    @Transactional
    @org.springframework.data.jpa.repository.Modifying
    @Query(value = "INSERT INTO remittance_payroll_batch_snapshot_records (snapshot_payroll_batch_id, payroll_monthly_record_tran_id) "
            + "VALUES (:payrollBatchId, :tranId)", nativeQuery = true)
    void insertSnapshotRecord(@Param("payrollBatchId") Long payrollBatchId, @Param("tranId") Long tranId);

    @Query(value = "SELECT payroll_monthly_record_tran_id FROM remittance_payroll_batch_snapshot_records "
            + "WHERE snapshot_payroll_batch_id = :payrollBatchId", nativeQuery = true)
    List<Long> findSnapshotRecordTranIds(@Param("payrollBatchId") Long payrollBatchId);
}
