package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.PimsVerificationDomain;
import in.gov.jci.hrms.entity.PimsVerificationDomainConfig;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PimsVerificationDomainConfigRepository extends JpaRepository<PimsVerificationDomainConfig, PimsVerificationDomain> {
}
