package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.LanguageMaster;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface LanguageMasterRepository extends JpaRepository<LanguageMaster, Long> {

    List<LanguageMaster> findByActiveTrueOrderByLabelAsc();

    Optional<LanguageMaster> findByCode(String code);
}
