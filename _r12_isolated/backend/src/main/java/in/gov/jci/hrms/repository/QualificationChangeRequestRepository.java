package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.PersonnelChangeRequestStatus;
import in.gov.jci.hrms.entity.QualificationChangeRequest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface QualificationChangeRequestRepository extends JpaRepository<QualificationChangeRequest, Long> {

    List<QualificationChangeRequest> findByEmployee_IdOrderByRaisedAtDesc(Long employeeId);

    Optional<QualificationChangeRequest> findByIdAndEmployee_Id(Long id, Long employeeId);

    boolean existsByExistingQualification_IdAndStatus(Long existingQualificationId, PersonnelChangeRequestStatus status);

    long countByRequestNumberStartingWith(String prefix);

    @Query("SELECT r FROM QualificationChangeRequest r WHERE "
            + "(:status IS NULL OR r.status = :status) AND "
            + "(:employeeId IS NULL OR r.employee.id = :employeeId) "
            + "ORDER BY r.raisedAt DESC")
    Page<QualificationChangeRequest> search(@Param("status") PersonnelChangeRequestStatus status, @Param("employeeId") Long employeeId, Pageable pageable);
}
