package in.gov.jci.hrms.repository;
import in.gov.jci.hrms.entity.PostMovementEventConsumption;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
public interface PostMovementEventConsumptionRepository extends JpaRepository<PostMovementEventConsumption, Long> {
    Optional<PostMovementEventConsumption> findByMovementEvent_IdAndConsumerCode(Long eventId, String consumerCode);
}
