package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.TravelClassMaster;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface TravelClassMasterRepository extends JpaRepository<TravelClassMaster, Long> {
    List<TravelClassMaster> findByActiveTrueOrderByJourneyModeAscTravelCategoryAscDisplayOrderAsc();
}
