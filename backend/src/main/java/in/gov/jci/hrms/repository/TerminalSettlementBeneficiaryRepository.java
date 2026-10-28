package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.TerminalSettlementBeneficiary;
import in.gov.jci.hrms.entity.TerminalSettlementStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface TerminalSettlementBeneficiaryRepository extends JpaRepository<TerminalSettlementBeneficiary, Long> {

    List<TerminalSettlementBeneficiary> findBySettlementId(Long settlementId);

    void deleteBySettlementId(Long settlementId);

    /** Payments & Remittance Workspace: row lock before the per-beneficiary payment-status transition. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from TerminalSettlementBeneficiary b where b.id = :id")
    Optional<TerminalSettlementBeneficiary> findByIdForUpdate(@Param("id") Long id);

    /** Payments & Remittance Workspace's Ready-for-Payment source query. */
    List<TerminalSettlementBeneficiary> findBySettlement_StatusAndPaymentStatus(TerminalSettlementStatus settlementStatus, String paymentStatus);
}
