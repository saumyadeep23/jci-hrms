package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.ReligionMaster;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ReligionMasterRepository extends JpaRepository<ReligionMaster, Long> {

    List<ReligionMaster> findByActiveTrueOrderByLabelAsc();

    Optional<ReligionMaster> findByCode(String code);
}
