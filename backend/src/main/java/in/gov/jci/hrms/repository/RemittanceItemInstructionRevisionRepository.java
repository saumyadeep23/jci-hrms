package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.RemittanceItemInstructionRevision;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface RemittanceItemInstructionRevisionRepository extends JpaRepository<RemittanceItemInstructionRevision, Long> {

    List<RemittanceItemInstructionRevision> findByItemIdOrderByRevisionNoDesc(Long itemId);

    Optional<RemittanceItemInstructionRevision> findByItemIdAndRevisionNo(Long itemId, int revisionNo);
}
