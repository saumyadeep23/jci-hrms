package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.LtcHandoffStatus;
import in.gov.jci.hrms.entity.LtcServiceBookHandoff;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface LtcServiceBookHandoffRepository extends JpaRepository<LtcServiceBookHandoff, Long> {

    Optional<LtcServiceBookHandoff> findBySanction_Id(Long sanctionId);

    Optional<LtcServiceBookHandoff> findByIdempotencyKey(String idempotencyKey);

    Optional<LtcServiceBookHandoff> findByApplication_Id(Long applicationId);

    List<LtcServiceBookHandoff> findBySanction_IdIn(Collection<Long> sanctionIds);

    long countByHandoffStatus(LtcHandoffStatus status);
}
