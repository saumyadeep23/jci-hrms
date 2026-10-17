package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.LtcApplicationAction;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface LtcApplicationActionRepository extends JpaRepository<LtcApplicationAction, Long> {

    List<LtcApplicationAction> findByApplication_IdOrderByActedAtAsc(Long applicationId);
}
