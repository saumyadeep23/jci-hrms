package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.PostReconciliationOutbox;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface PostReconciliationOutboxRepository extends JpaRepository<PostReconciliationOutbox, Long> {

    List<PostReconciliationOutbox> findByRequest_IdOrderByCreatedAtAsc(Long requestId);
}
