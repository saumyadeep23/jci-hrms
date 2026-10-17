package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.LtcJourneyLeg;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface LtcJourneyLegRepository extends JpaRepository<LtcJourneyLeg, Long> {

    List<LtcJourneyLeg> findByApplication_IdOrderBySequenceNoAsc(Long applicationId);

    Optional<LtcJourneyLeg> findByIdAndApplication_Id(Long id, Long applicationId);

    long countByApplication_Id(Long applicationId);

    void deleteByApplication_Id(Long applicationId);
}
