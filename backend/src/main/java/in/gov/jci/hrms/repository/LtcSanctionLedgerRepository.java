package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.LtcSanctionLedger;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface LtcSanctionLedgerRepository extends JpaRepository<LtcSanctionLedger, Long> {

    Optional<LtcSanctionLedger> findBySanctionReference(String sanctionReference);

    Optional<LtcSanctionLedger> findByIdempotencyKey(String idempotencyKey);

    Optional<LtcSanctionLedger> findByEntitlement_Id(Long entitlementId);

    List<LtcSanctionLedger> findByEmployee_IdOrderBySanctionedAtDesc(Long employeeId);

    @Query(value = "SELECT NEXTVAL('ltc_sanction_ref_seq')", nativeQuery = true)
    Long nextSanctionRefSeq();
}
