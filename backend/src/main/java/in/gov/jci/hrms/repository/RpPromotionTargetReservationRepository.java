package in.gov.jci.hrms.repository;
import in.gov.jci.hrms.entity.RpPromotionTargetReservation; import org.springframework.data.jpa.repository.JpaRepository; import java.util.*;
public interface RpPromotionTargetReservationRepository extends JpaRepository<RpPromotionTargetReservation,UUID>{ Optional<RpPromotionTargetReservation> findByTargetPost_IdAndStatus(Long postId,String status); Optional<RpPromotionTargetReservation> findByOrder_IdAndStatus(UUID orderId,String status); Optional<RpPromotionTargetReservation> findByIdempotencyKey(String key); }
