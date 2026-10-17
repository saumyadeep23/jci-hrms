package in.gov.jci.hrms.repository;
import in.gov.jci.hrms.entity.EsbEventLedger;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
public interface EsbEventLedgerRepository extends JpaRepository<EsbEventLedger, Long> {
    List<EsbEventLedger> findByEsbMasterIdAndPartNumberOrderByEffectiveDateDescEventRankAscOrderDateDescOrderReferenceDescIdDesc(Long esbMasterId, String partNumber);
    boolean existsByEsbMasterIdAndPartNumberAndSourceModuleAndSourceTransactionId(Long esbMasterId, String partNumber, String sourceModule, String sourceTransactionId);
    EsbEventLedger findTopByEsbMasterIdOrderByEffectiveDateDescEventRankAscOrderDateDescOrderReferenceDescIdDesc(Long esbMasterId);
}
