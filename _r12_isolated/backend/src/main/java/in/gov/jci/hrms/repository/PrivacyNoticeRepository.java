package in.gov.jci.hrms.repository;
import in.gov.jci.hrms.entity.PrivacyNotice;
import java.time.Instant;
import java.util.Optional;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
public interface PrivacyNoticeRepository extends JpaRepository<PrivacyNotice, Long> {
 @Query("select n from PrivacyNotice n where n.active=true and n.effectiveFrom<=:now and (n.effectiveTo is null or n.effectiveTo>:now) order by n.effectiveFrom desc")
 Optional<PrivacyNotice> findActive(@Param("now") Instant now);
}
