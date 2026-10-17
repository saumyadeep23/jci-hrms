package in.gov.jci.hrms.service;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.*;
import jakarta.transaction.Transactional;
import org.springframework.stereotype.Service;
import java.util.UUID;
import java.util.Optional;
@Service
public class PersonalFilePurgeAttemptService {
 private final EmployeeDocumentPurgeAttemptRepository attempts; private final EmployeeDocumentDispositionRepository dispositions;
 public PersonalFilePurgeAttemptService(EmployeeDocumentPurgeAttemptRepository attempts,EmployeeDocumentDispositionRepository dispositions){this.attempts=attempts;this.dispositions=dispositions;}
 public Optional<EmployeeDocumentPurgeAttempt> find(UUID operationId){return attempts.findByOperationId(operationId);}
 @Transactional(Transactional.TxType.REQUIRES_NEW) public EmployeeDocumentPurgeAttempt begin(Long dispositionId,UUID operationId,Employee executor){return attempts.findByOperationId(operationId).orElseGet(()->{EmployeeDocumentDisposition d=dispositions.findById(dispositionId).orElseThrow(()->new IllegalArgumentException("Disposition not found"));d.beginExecution();Integer n=attempts.findTopByDispositionIdOrderByAttemptNumberDesc(dispositionId).map(a->a.getAttemptNumber()+1).orElse(1);return attempts.save(new EmployeeDocumentPurgeAttempt(d,operationId,n,executor,DocumentPurgeStorageOutcome.FAILED_RETRYABLE));});}
 @Transactional(Transactional.TxType.REQUIRES_NEW) public void finish(UUID operationId,DocumentPurgeStorageOutcome outcome,String code){EmployeeDocumentPurgeAttempt a=attempts.findByOperationId(operationId).orElseThrow(()->new IllegalStateException("Purge attempt not found"));a.recordOutcome(outcome,code);EmployeeDocumentDisposition d=dispositions.findById(a.getDisposition().getId()).orElseThrow(()->new IllegalStateException("Disposition not found"));if(outcome==DocumentPurgeStorageOutcome.PURGED||outcome==DocumentPurgeStorageOutcome.ALREADY_ABSENT)d.completeExecution();else d.failExecution(outcome==DocumentPurgeStorageOutcome.FAILED_RETRYABLE);}
}
