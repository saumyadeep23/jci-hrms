package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.PostCodeSequenceCounter;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface PostCodeSequenceCounterRepository extends JpaRepository<PostCodeSequenceCounter, Long> {

    /** Locks the counter row for pessimistic exclusive update. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM PostCodeSequenceCounter c WHERE c.prefixKey = :prefixKey")
    Optional<PostCodeSequenceCounter> findByPrefixKeyForUpdate(@Param("prefixKey") String prefixKey);
}
