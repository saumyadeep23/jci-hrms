package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.PimsDomainVerification;
import in.gov.jci.hrms.entity.PimsVerificationDomain;
import in.gov.jci.hrms.entity.PimsVerificationState;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface PimsDomainVerificationRepository extends JpaRepository<PimsDomainVerification, Long> {

    List<PimsDomainVerification> findByEmployee_Id(Long employeeId);

    Optional<PimsDomainVerification> findByEmployee_IdAndDomain(Long employeeId, PimsVerificationDomain domain);

    boolean existsByEmployee_IdAndDomainAndState(Long employeeId, PimsVerificationDomain domain, PimsVerificationState state);
}
