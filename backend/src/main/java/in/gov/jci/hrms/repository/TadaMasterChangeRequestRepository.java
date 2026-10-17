package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.TadaMasterChangeRequest;
import in.gov.jci.hrms.entity.TadaMasterChangeStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TadaMasterChangeRequestRepository extends JpaRepository<TadaMasterChangeRequest, Long> {

    Page<TadaMasterChangeRequest> findByStatus(TadaMasterChangeStatus status, Pageable pageable);
}
