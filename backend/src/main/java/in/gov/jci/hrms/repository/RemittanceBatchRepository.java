package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.RemittanceBatch;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface RemittanceBatchRepository extends JpaRepository<RemittanceBatch, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from RemittanceBatch b where b.id = :id")
    Optional<RemittanceBatch> findForUpdate(@Param("id") Long id);

    Page<RemittanceBatch> findByOffice_IdIn(java.util.Collection<Long> officeIds, Pageable pageable);

    Page<RemittanceBatch> findAllBy(Pageable pageable);
}
