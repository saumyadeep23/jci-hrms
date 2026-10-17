package in.gov.jci.hrms.repository;
import in.gov.jci.hrms.entity.RpPromotionOrderAudit; import org.springframework.data.jpa.repository.JpaRepository; import java.util.*;
public interface RpPromotionOrderAuditRepository extends JpaRepository<RpPromotionOrderAudit,Long>{ List<RpPromotionOrderAudit> findByOrder_IdOrderByIdAsc(UUID orderId); boolean existsByOrder_IdAndActionCode(UUID orderId,String actionCode); }
