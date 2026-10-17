package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.LeaveLinkOfficerEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Collection;
import java.util.List;

public interface LeaveLinkOfficerEventRepository extends JpaRepository<LeaveLinkOfficerEvent, Long> {
    List<LeaveLinkOfficerEvent> findByAssignmentIdInOrderByIdAsc(Collection<Long> assignmentIds);
}
