package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.TerminalLeaveVerificationCertificate;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface TerminalLeaveVerificationCertificateRepository extends JpaRepository<TerminalLeaveVerificationCertificate, Long> {
    List<TerminalLeaveVerificationCertificate> findBySettlementIdOrderByIdAsc(Long settlementId);
    Optional<TerminalLeaveVerificationCertificate> findFirstBySettlementIdAndStatusInOrderByIdDesc(Long settlementId, Collection<TerminalLeaveVerificationCertificate.Status> statuses);
}
