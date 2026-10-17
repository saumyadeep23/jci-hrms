package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.LateCondonationRecord;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface LateCondonationRecordRepository extends JpaRepository<LateCondonationRecord, Long> {
    List<LateCondonationRecord> findByCycleIdOrderByEmployeeIdAscAttendanceDateAsc(Long cycleId);

    List<LateCondonationRecord> findByBatchIdOrderByEmployeeIdAscAttendanceDateAsc(Long batchId);

    List<LateCondonationRecord> findByCycleIdAndStatus(Long cycleId, LateCondonationRecord.Status status);

    Optional<LateCondonationRecord> findByPenaltyLedgerEntryId(Long penaltyLedgerEntryId);

    List<LateCondonationRecord> findByPenaltyLedgerEntryIdIn(Collection<Long> penaltyLedgerEntryIds);

    List<LateCondonationRecord> findByEmployeeIdOrderByAttendanceDateDesc(Long employeeId);

    boolean existsByPenaltyLedgerEntryId(Long penaltyLedgerEntryId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from LateCondonationRecord r where r.id in :ids order by r.id")
    List<LateCondonationRecord> lockAll(@Param("ids") Collection<Long> ids);
}
