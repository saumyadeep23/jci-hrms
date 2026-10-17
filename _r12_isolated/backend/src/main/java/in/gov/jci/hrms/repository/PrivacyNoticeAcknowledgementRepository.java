package in.gov.jci.hrms.repository;
import in.gov.jci.hrms.entity.PrivacyNoticeAcknowledgement;
import java.util.*;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.*;
public interface PrivacyNoticeAcknowledgementRepository extends JpaRepository<PrivacyNoticeAcknowledgement, Long> {
 @Lock(LockModeType.PESSIMISTIC_WRITE) Optional<PrivacyNoticeAcknowledgement> findByCorrelationId(UUID correlationId);
}
