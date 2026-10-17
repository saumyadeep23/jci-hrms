package in.gov.jci.hrms.repository;
import in.gov.jci.hrms.entity.EsbReconciliationQueue;
import org.springframework.data.jpa.repository.JpaRepository;
public interface EsbReconciliationQueueRepository extends JpaRepository<EsbReconciliationQueue,Long>{ boolean existsByEventIdAndIssueTypeAndStatusIn(Long eventId,String issueType,java.util.Collection<String> statuses); long countByEsbMasterIdAndStatusIn(Long masterId,java.util.Collection<String> statuses); java.util.List<EsbReconciliationQueue> findByIssueTypeAndStatus(String issueType,String status); java.util.List<EsbReconciliationQueue> findByStatus(String status); }
