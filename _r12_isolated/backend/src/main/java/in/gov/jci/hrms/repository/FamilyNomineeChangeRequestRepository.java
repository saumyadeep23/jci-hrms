package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.FamilyNomineeChangeRequest;
import in.gov.jci.hrms.entity.PersonnelChangeRequestStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface FamilyNomineeChangeRequestRepository extends JpaRepository<FamilyNomineeChangeRequest, Long> {

    List<FamilyNomineeChangeRequest> findByEmployee_IdOrderByRaisedAtDesc(Long employeeId);

    Optional<FamilyNomineeChangeRequest> findByIdAndEmployee_Id(Long id, Long employeeId);

    boolean existsByEmployee_IdAndStatus(Long employeeId, PersonnelChangeRequestStatus status);

    long countByRequestNumberStartingWith(String prefix);

    @Query("SELECT r FROM FamilyNomineeChangeRequest r WHERE "
            + "(:status IS NULL OR r.status = :status) AND "
            + "(:employeeId IS NULL OR r.employee.id = :employeeId) "
            + "ORDER BY r.raisedAt DESC")
    Page<FamilyNomineeChangeRequest> search(@Param("status") PersonnelChangeRequestStatus status, @Param("employeeId") Long employeeId, Pageable pageable);
}
