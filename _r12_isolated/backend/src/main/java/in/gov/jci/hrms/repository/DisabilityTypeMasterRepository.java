package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.DisabilityTypeMaster;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface DisabilityTypeMasterRepository extends JpaRepository<DisabilityTypeMaster, Long> {

    List<DisabilityTypeMaster> findByActiveTrueOrderByLabelAsc();

    /** Insertion order = the approved display order (VH, HH, OH, MH). */
    List<DisabilityTypeMaster> findByActiveTrueOrderByIdAsc();

    Optional<DisabilityTypeMaster> findByCode(String code);
}
