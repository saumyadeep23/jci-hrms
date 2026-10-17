package in.gov.jci.hrms.repository;
import in.gov.jci.hrms.entity.SeniorityDraftEntry;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface SeniorityDraftEntryRepository extends JpaRepository<SeniorityDraftEntry, Long> {
    List<SeniorityDraftEntry> findByRegister_IdOrderBySeniorityRank(Long registerId);
    Optional<SeniorityDraftEntry> findByRegister_IdAndEmployee_Id(Long registerId, Long employeeId);
    boolean existsByRegister_IdAndEmployee_Id(Long registerId, Long employeeId);
    boolean existsByRegister_IdAndSeniorityRank(Long registerId, int rank);
    void deleteByRegister_Id(Long registerId);
}
