package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.PersonalParticularType;
import in.gov.jci.hrms.entity.PersonalParticularsChangeRequest;
import in.gov.jci.hrms.entity.PersonalParticularsChangeRequestStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface PersonalParticularsChangeRequestRepository extends JpaRepository<PersonalParticularsChangeRequest, Long> {

    List<PersonalParticularsChangeRequest> findByEmployee_IdOrderByRaisedAtDesc(Long employeeId);

    Optional<PersonalParticularsChangeRequest> findByIdAndEmployee_Id(Long id, Long employeeId);

    /** DB-level guard is the partial unique index ux_ppcr_pending_per_employee_type (V127); this mirrors it in application code so the service can surface a clean 409 instead of a raw constraint-violation 500 - same pattern as CpfTransactionDisputeRepository's duplicate-active-dispute check. */
    boolean existsByEmployee_IdAndParticularTypeAndStatus(Long employeeId, PersonalParticularType particularType, PersonalParticularsChangeRequestStatus status);

    long countByRequestNumberStartingWith(String prefix);

    @Query("SELECT r FROM PersonalParticularsChangeRequest r WHERE "
            + "(:requestNumber IS NULL OR r.requestNumber = :requestNumber) AND "
            + "(:employeeId IS NULL OR r.employee.id = :employeeId) AND "
            + "(:particularType IS NULL OR r.particularType = :particularType) AND "
            + "(:status IS NULL OR r.status = :status)")
    Page<PersonalParticularsChangeRequest> search(@Param("requestNumber") String requestNumber,
                                                    @Param("employeeId") Long employeeId,
                                                    @Param("particularType") PersonalParticularType particularType,
                                                    @Param("status") PersonalParticularsChangeRequestStatus status,
                                                    Pageable pageable);
}
