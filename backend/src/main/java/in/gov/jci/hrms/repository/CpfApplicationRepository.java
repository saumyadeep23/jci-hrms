package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.CpfApplication;
import in.gov.jci.hrms.entity.CpfApplicationStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import jakarta.persistence.LockModeType;

import java.util.List;
import java.util.UUID;
import java.util.Optional;

public interface CpfApplicationRepository extends JpaRepository<CpfApplication, UUID> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM CpfApplication a WHERE a.id = :id")
    Optional<CpfApplication> findByIdForUpdate(UUID id);

    List<CpfApplication> findByEmployeeCodeOrderByCreatedAtDesc(String employeeCode);

    List<CpfApplication> findByEmployeeCodeAndPurpose_IdAndStatusIn(String employeeCode, UUID purposeId, List<CpfApplicationStatus> statuses);

    long countByApplicationNumberStartingWith(String prefix);
}
