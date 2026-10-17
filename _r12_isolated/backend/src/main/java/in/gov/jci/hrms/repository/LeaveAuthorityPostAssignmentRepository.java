package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.LeaveAuthorityPostAssignment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;

public interface LeaveAuthorityPostAssignmentRepository extends JpaRepository<LeaveAuthorityPostAssignment, Long> {
    @Query("SELECT a FROM LeaveAuthorityPostAssignment a WHERE a.authorityRole.roleCode = :roleCode "
            + "AND a.active = true AND a.effectiveFrom <= :date "
            + "AND (a.effectiveTo IS NULL OR a.effectiveTo >= :date) "
            + "AND (:officeId IS NULL AND a.office IS NULL OR a.office.id = :officeId)")
    List<LeaveAuthorityPostAssignment> findEffective(@Param("roleCode") String roleCode,
                                                      @Param("officeId") Long officeId,
                                                      @Param("date") LocalDate date);
}
