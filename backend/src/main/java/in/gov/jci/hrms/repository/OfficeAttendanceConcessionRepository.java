package in.gov.jci.hrms.repository;
import in.gov.jci.hrms.entity.*;
import org.springframework.data.jpa.repository.JpaRepository;
import java.time.LocalDate;
import java.util.List;
public interface OfficeAttendanceConcessionRepository extends JpaRepository<OfficeAttendanceConcession, Long> {
 List<OfficeAttendanceConcession> findByAttendanceDateAndStatus(LocalDate date, OfficeAttendanceConcessionStatus status);
 List<OfficeAttendanceConcession> findByAttendanceDateOrderByIdDesc(LocalDate date);
}
