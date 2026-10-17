package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.PostMovementEvent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface PostMovementEventRepository extends JpaRepository<PostMovementEvent, Long> {

    List<PostMovementEvent> findByRequest_Id(Long requestId);
}
