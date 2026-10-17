package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.LtcHandoffStatus;
import in.gov.jci.hrms.entity.LtcTadaHandoff;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface LtcTadaHandoffRepository extends JpaRepository<LtcTadaHandoff, Long> {

    Optional<LtcTadaHandoff> findBySanction_Id(Long sanctionId);

    Optional<LtcTadaHandoff> findByApplication_Id(Long applicationId);

    Optional<LtcTadaHandoff> findByIdempotencyKey(String idempotencyKey);

    List<LtcTadaHandoff> findByHandoffStatusOrderByCreatedAtAsc(LtcHandoffStatus status);

    List<LtcTadaHandoff> findBySanction_IdIn(Collection<Long> sanctionIds);

    long countByHandoffStatus(LtcHandoffStatus status);
}
