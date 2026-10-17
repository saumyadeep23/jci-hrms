package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.LtcMetroAreaLocality;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface LtcMetroAreaLocalityRepository extends JpaRepository<LtcMetroAreaLocality, Long> {

    Optional<LtcMetroAreaLocality> findByLocalityNormalizedAndState(String localityNormalized, String state);

    List<LtcMetroAreaLocality> findByMetroAreaCode(String metroAreaCode);
}
