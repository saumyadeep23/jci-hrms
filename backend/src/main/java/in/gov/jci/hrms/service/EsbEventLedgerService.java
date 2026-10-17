package in.gov.jci.hrms.service;
import in.gov.jci.hrms.entity.EsbEventLedger;
import in.gov.jci.hrms.repository.EsbEventLedgerRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
@Service
public class EsbEventLedgerService {
 private final EsbEventLedgerRepository ledger;
 public EsbEventLedgerService(EsbEventLedgerRepository ledger){this.ledger=ledger;}
 /** Descending query order supports reverse chronological service-book presentation. */
 @Transactional(readOnly=true) public List<EsbEventLedger> getChronologicalLedger(Long esbMasterId, String partNumber) {
  if(esbMasterId==null || partNumber==null || partNumber.isBlank()) throw new IllegalArgumentException("esbMasterId and partNumber are required");
  return ledger.findByEsbMasterIdAndPartNumberOrderByEffectiveDateDescEventRankAscOrderDateDescOrderReferenceDescIdDesc(esbMasterId,partNumber.trim());
 }
}
