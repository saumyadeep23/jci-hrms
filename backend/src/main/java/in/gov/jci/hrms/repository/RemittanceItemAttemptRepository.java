package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.RemittanceItemAttempt;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface RemittanceItemAttemptRepository extends JpaRepository<RemittanceItemAttempt, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from RemittanceItemAttempt a where a.id = :id")
    Optional<RemittanceItemAttempt> findForUpdate(@Param("id") Long id);

    List<RemittanceItemAttempt> findByItemIdOrderByAttemptNoDesc(Long itemId);

    int countByItemId(Long itemId);

    /** Used by the release precondition (plan §8): any attempt not yet finalized blocks release. */
    boolean existsByItemIdAndFinalizedOutcomeIdIsNull(Long itemId);
}
