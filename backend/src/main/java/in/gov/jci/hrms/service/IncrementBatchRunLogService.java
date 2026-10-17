package in.gov.jci.hrms.service;
import in.gov.jci.hrms.dto.IncrementBatchProcessRequest;
import in.gov.jci.hrms.entity.IncrementBatchRun;
import in.gov.jci.hrms.repository.IncrementBatchRunRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
@Service public class IncrementBatchRunLogService {
 private final IncrementBatchRunRepository runs;
 public IncrementBatchRunLogService(IncrementBatchRunRepository runs){this.runs=runs;}
 @Transactional(propagation=Propagation.REQUIRES_NEW) public Long start(IncrementBatchProcessRequest r){return runs.save(new IncrementBatchRun(r.orderNumber(),r.orderDate(),r.employeeIds().size())).getId();}
 @Transactional(propagation=Propagation.REQUIRES_NEW) public void complete(Long id,int processed,int skipped){runs.findById(id).ifPresent(x->{x.complete(processed,skipped);runs.save(x);});}
 @Transactional(propagation=Propagation.REQUIRES_NEW) public void fail(Long id,Exception e){runs.findById(id).ifPresent(x->{x.fail(e);runs.save(x);});}
}
