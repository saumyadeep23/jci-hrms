package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.PimsIssueStatus;
import in.gov.jci.hrms.entity.PimsVerificationDomain;
import in.gov.jci.hrms.entity.PimsVerificationIssue;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface PimsVerificationIssueRepository extends JpaRepository<PimsVerificationIssue, Long> {

    List<PimsVerificationIssue> findByEmployee_IdOrderByRaisedAtDesc(Long employeeId);

    Optional<PimsVerificationIssue> findByIdAndEmployee_Id(Long id, Long employeeId);

    long countByEmployee_IdAndDomainAndStatus(Long employeeId, PimsVerificationDomain domain, PimsIssueStatus status);
}
