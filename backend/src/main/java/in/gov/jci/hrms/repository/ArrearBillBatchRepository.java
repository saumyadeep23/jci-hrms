package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.ArrearBillBatch;
import in.gov.jci.hrms.entity.ArrearBillBatchStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ArrearBillBatchRepository extends JpaRepository<ArrearBillBatch, Long> {
    List<ArrearBillBatch> findByStatusOrderByIdDesc(ArrearBillBatchStatus status);
    List<ArrearBillBatch> findAllByOrderByIdDesc();
}
