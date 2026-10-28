package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.MedicalClaimBillLine;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface MedicalClaimBillLineRepository extends JpaRepository<MedicalClaimBillLine, Long> {

    List<MedicalClaimBillLine> findByClaim_IdOrderByIdAsc(Long claimId);

    Optional<MedicalClaimBillLine> findByIdAndClaim_Id(Long id, Long claimId);

    /** MED-12A apply(): cross-run duplicate prevention by positional expense identity. */
    Optional<MedicalClaimBillLine> findByClaim_IdAndExpenseIdentityKey(Long claimId, String expenseIdentityKey);
}
