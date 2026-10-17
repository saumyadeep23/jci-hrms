package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.PostAuditEvent;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface PostAuditEventRepository extends JpaRepository<PostAuditEvent, Long> {

    List<PostAuditEvent> findByPost_IdOrderByEventAtDesc(Long postId);

    Page<PostAuditEvent> findByPost_IdOrderByEventAtDesc(Long postId, Pageable pageable);
}
