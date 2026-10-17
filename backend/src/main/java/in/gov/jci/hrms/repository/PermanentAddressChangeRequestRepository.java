package in.gov.jci.hrms.repository;
import in.gov.jci.hrms.entity.*;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.repository.*;
import java.util.*;
public interface PermanentAddressChangeRequestRepository extends JpaRepository<PermanentAddressChangeRequest,Long> {
  Optional<PermanentAddressChangeRequest> findByIdAndEmployee_Id(Long id, Long employeeId);
  List<PermanentAddressChangeRequest> findByEmployee_IdOrderByRaisedAtDesc(Long employeeId);
  boolean existsByEmployee_IdAndStatus(Long employeeId, PersonnelChangeRequestStatus status);
  long countByRequestNumberStartingWith(String prefix);
  @Query("select r from PermanentAddressChangeRequest r where (:status is null or r.status=:status) and (:employeeId is null or r.employee.id=:employeeId)") Page<PermanentAddressChangeRequest> search(PersonnelChangeRequestStatus status, Long employeeId, Pageable pageable);
}
